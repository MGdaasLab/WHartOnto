package com.mgdaas.whartonto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 看板“点卡片图元钻取”的往返契约:聚合分桶读哪个时间来源,钻取谓词就必须读同一个,
 * 否则桶里写着 2 个对象、点进去却是 0 个(读了不存在的 properties.updatedAt)或整份结果集。
 *
 * <p>对象类型刻意不声明 {@code updatedAt}:系统时间戳只存在于 object_record 的列上。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuiverDrillRoundTripTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OBJECT_TYPE_ID = "87000000-0000-0000-0000-000000000011";
    private static final String ONTOLOGY_VERSION_ID = "87000000-0000-0000-0000-000000000012";
    private static final DateTimeFormatter SQL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter WINDOW_START = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** 桶起点(yyyy-MM-dd),由真实的 updated_at 推出,断言不会随日期漂移。 */
    private String bucketDate;
    private String nextBucketDate;
    /** 前端 30d 时间窗口下发的下界(yyyy-MM-ddTHH:mm:ss)。 */
    private String windowStart;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        deleteFixtures();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'drill_customer', 'Drill Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, OBJECT_TYPE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'status', 'Status', 'string', false, 1),
                       (RANDOM_UUID(), ?, ?, 'signed_on', 'Signed On', 'date', false, 2)
                """, PROJECT_ID, OBJECT_TYPE_ID, PROJECT_ID, OBJECT_TYPE_ID);

        LocalDateTime now = LocalDateTime.now().withNano(0);
        LocalDateTime inBucket = now.minusDays(10).withHour(9).withMinute(0).withSecond(0);
        LocalDateTime inBucketLater = inBucket.withHour(18);
        LocalDateTime nextBucket = inBucket.plusDays(1).withHour(9);
        LocalDateTime stale = now.minusDays(120).withHour(9).withMinute(0).withSecond(0);

        // 同一个 updated_at 桶里的两种声明式日期写法:纯日期与完整时间戳,分桶与钻取都要认
        insertObject("A", "{\"status\":\"ACTIVE\",\"signed_on\":\"" + inBucket.toLocalDate() + "\"}", inBucket);
        insertObject("B", "{\"status\":\"ACTIVE\",\"signed_on\":\"" + inBucket + "\"}", inBucketLater);
        insertObject("C", "{\"status\":\"CLOSED\",\"signed_on\":\"" + nextBucket.toLocalDate() + "\"}", nextBucket);
        insertObject("D", "{\"status\":\"ACTIVE\",\"signed_on\":\"" + stale.toLocalDate() + "\"}", stale);

        bucketDate = inBucket.toLocalDate().toString();
        nextBucketDate = nextBucket.toLocalDate().toString();
        windowStart = now.minusDays(30).format(WINDOW_START);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void drillsTheBucketTheAggregateCountedForTheSystemTimestampProperty() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        // 1. 按 updatedAt 分桶:窗口内的两天各一个桶,120 天前的 D 被时间窗口挡在候选集外
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "groupBy":{"type":"DATE_BUCKET","property":"updatedAt","interval":"DAY"},
                                  "timeWindow":{"property":"updatedAt","interval":"DAY","range":"30d"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.buckets.length()").value(2))
                .andExpect(jsonPath("$.data.buckets[0].key").value(bucketDate))
                .andExpect(jsonPath("$.data.buckets[0].values.COUNT").value(2))
                .andExpect(jsonPath("$.data.buckets[1].key").value(nextBucketDate))
                .andExpect(jsonPath("$.data.buckets[1].values.COUNT").value(1));

        // 2. 钻取第一个桶:前端下发的是 窗口下界 AND [桶起点, 下一桶起点)
        String drill = """
                {
                  "objectTypeId":"%s",
                  "where":{"kind":"GROUP","operator":"AND","children":[
                    {"kind":"PREDICATE","operator":"GTE","property":"updatedAt","value":"%s"},
                    {"kind":"GROUP","operator":"AND","children":[
                      {"kind":"PREDICATE","operator":"GTE","property":"updatedAt","value":"%s"},
                      {"kind":"PREDICATE","operator":"LT","property":"updatedAt","value":"%s"}
                    ]}
                  ]},
                  "sort":[{"field":"primaryKey","direction":"ASC"}],
                  "page":0,
                  "size":50
                }
                """.formatted(OBJECT_TYPE_ID, windowStart, bucketDate, nextBucketDate);

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json").content(drill).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("A"))
                .andExpect(jsonPath("$.data.items[1].primaryKey").value("B"));

        // 3. 反证:同一份 where 之外还有 C、D,说明钻取确实收窄了而不是“整份结果集”
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","sort":[{"field":"primaryKey","direction":"ASC"}],"page":0,"size":50}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(4));
    }

    @Test
    void drillsTheBucketTheAggregateCountedForADeclaredDateProperty() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "groupBy":{"type":"DATE_BUCKET","property":"signed_on","interval":"DAY"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.buckets.length()").value(3))
                .andExpect(jsonPath("$.data.buckets[1].key").value(bucketDate))
                .andExpect(jsonPath("$.data.buckets[1].values.COUNT").value(2));

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "where":{"kind":"GROUP","operator":"AND","children":[
                                    {"kind":"PREDICATE","operator":"GTE","property":"signed_on","value":"%s"},
                                    {"kind":"PREDICATE","operator":"LT","property":"signed_on","value":"%s"}
                                  ]},
                                  "sort":[{"field":"primaryKey","direction":"ASC"}],
                                  "page":0,
                                  "size":50
                                }
                                """.formatted(OBJECT_TYPE_ID, bucketDate, nextBucketDate))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("A"))
                .andExpect(jsonPath("$.data.items[1].primaryKey").value("B"));
    }

    @Test
    void stillRejectsPredicatesOnUndeclaredAndSortOnlyProperties() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "where":{"kind":"PREDICATE","operator":"GTE","property":"declared_nowhere","value":"x"},
                                  "sort":[{"field":"primaryKey","direction":"ASC"}],"page":0,"size":50
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_PROPERTY_INVALID"));

        // primaryKey 仍然只对排序开放,不能变成谓词属性
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "where":{"kind":"PREDICATE","operator":"EQ","property":"primaryKey","value":"A"},
                                  "sort":[{"field":"primaryKey","direction":"ASC"}],"page":0,"size":50
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_PROPERTY_INVALID"));
    }

    private void insertObject(String primaryKey, String properties, LocalDateTime timestamp) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version,
                    created_at, updated_at
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, RANDOM_UUID(), ?, ?)
                """,
                PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, primaryKey,
                properties, properties, "d".repeat(64),
                timestamp.format(SQL_TIMESTAMP), timestamp.format(SQL_TIMESTAMP));
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
    }
}
