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
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuiverAggregationControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OTHER_PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String OBJECT_TYPE_ID = "87000000-0000-0000-0000-000000000001";
    private static final String ONTOLOGY_VERSION_ID = "87000000-0000-0000-0000-000000000002";
    /** 项目内的 VIEWER:有 PROJECT_READ/MEMBER_READ,但既没有 ANALYTICS_READ 也没有 OBJECT_EXPLORE。 */
    private static final String VIEWER_ID = "00000000-0000-0000-0000-000000000903";
    private static final String VIEWER_MEMBER_ID = "11000000-0000-0000-0000-000000000903";
    private static final String VIEWER_USERNAME = "quiver-viewer";
    private static final String VIEWER_PASSWORD = "viewer123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        deleteFixtures();
        seedViewerMember();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'quiver_customer', 'Quiver Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, OBJECT_TYPE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'status', 'Status', 'string', false, 1),
                       (RANDOM_UUID(), ?, ?, 'amount', 'Amount', 'number', false, 2)
                """, PROJECT_ID, OBJECT_TYPE_ID, PROJECT_ID, OBJECT_TYPE_ID);
        insertObject("a", "{\"status\":\"ACTIVE\",\"amount\":100}", "2026-09-01 10:00:00");
        insertObject("b", "{\"status\":\"ACTIVE\",\"amount\":200}", "2026-09-02 10:00:00");
        insertObject("c", "{\"status\":\"CLOSED\",\"amount\":50}", "2026-09-03 10:00:00");
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        deleteViewerMember();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void analystAggregatesKpisAndGroupedBuckets() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[
                                    {"type":"COUNT"},
                                    {"type":"SUM","property":"amount"}
                                  ]
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectCount").value(3))
                .andExpect(jsonPath("$.data.buckets[0].values.COUNT").value(3))
                .andExpect(jsonPath("$.data.buckets[0].values.SUM_amount").value(350));

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "groupBy":{"type":"PROPERTY","property":"status"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.buckets.length()").value(2))
                .andExpect(jsonPath("$.data.buckets[0].key").value("ACTIVE"))
                .andExpect(jsonPath("$.data.buckets[0].values.COUNT").value(2));
    }

    @Test
    void rejectsInvalidGroupPropertyWithStableErrorCode() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "groupBy":{"type":"PROPERTY","property":"nope"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_GROUP_PROPERTY_INVALID"));
    }

    @Test
    void appliesTheTimeWindowToTheCandidateSet() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        // 相对当前时间落数据,窗口断言不会随真实日期漂移
        insertObject("recent", "{\"status\":\"ACTIVE\",\"amount\":10}", now.minusDays(3).format(formatter));
        insertObject("stale", "{\"status\":\"ACTIVE\",\"amount\":20}", now.minusDays(400).format(formatter));

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "timeWindow":{"property":"updatedAt","interval":"DAY","range":"30d"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectCount").value(1))
                .andExpect(jsonPath("$.data.buckets[0].values.COUNT").value(1));

        // 省略 timeWindow 时保持原有的全量候选集契约
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","aggregations":[{"type":"COUNT"}]}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectCount").value(2));
    }

    @Test
    void rejectsAnUnknownTimeWindowRangeWithStableErrorCode() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "aggregations":[{"type":"COUNT"}],
                                  "timeWindow":{"property":"updatedAt","interval":"DAY","range":"1y"}
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_TIME_WINDOW_INVALID"));
    }

    @Test
    void enforcesProjectIsolationAndPermission() throws Exception {
        var viewer = TestAuth.session(mockMvc, "analyst", "viewer123");
        var admin = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", OTHER_PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","aggregations":[{"type":"COUNT"}]}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(viewer))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", OTHER_PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","aggregations":[{"type":"COUNT"}]}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(admin))
                .andExpect(status().isNotFound());
    }

    /**
     * §11 RBAC:项目成员也可能是 VIEWER。VIEWER 有 PROJECT_READ/MEMBER_READ,
     * 但既没有 ANALYTICS_READ 也没有 OBJECT_EXPLORE,Quiver 的三个读取入口都必须 403,
     * 且错误码是 PROJECT_FORBIDDEN 而不是“资源不存在”之类会掩盖越权的码。
     */
    @Test
    void viewerMemberIsForbiddenOnEveryQuiverReadSurface() throws Exception {
        var viewer = TestAuth.session(mockMvc, VIEWER_USERNAME, VIEWER_PASSWORD);

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","aggregations":[{"type":"COUNT"}]}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(viewer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, UUID.randomUUID())
                        .cookie(viewer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .cookie(viewer))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void supportsContainsPredicateOnEnumPropertyInAggregation() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, rule_json, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'customer_type', '客户类型', 'enum', false, '{"enumValues":["对公","个人"]}', 3)
                """, PROJECT_ID, OBJECT_TYPE_ID);
        insertObject("d", "{\"status\":\"ACTIVE\",\"amount\":300,\"customer_type\":\"对公\"}", "2026-09-04 10:00:00");
        insertObject("e", "{\"status\":\"ACTIVE\",\"amount\":400,\"customer_type\":\"个人\"}", "2026-09-05 10:00:00");

        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/aggregate", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "objectTypeId":"%s",
                                  "where":{
                                    "objectTypeId":"%s",
                                    "where":{
                                      "kind":"GROUP",
                                      "operator":"AND",
                                      "children":[
                                        {"kind":"PREDICATE","operator":"CONTAINS","property":"customer_type","value":"对公"}
                                      ]
                                    },
                                    "sort":[{"field":"primaryKey","direction":"ASC"}],
                                    "page":0,
                                    "size":1
                                  },
                                  "aggregations":[{"type":"COUNT"}]
                                }
                                """.formatted(OBJECT_TYPE_ID, OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.objectCount").value(1))
                .andExpect(jsonPath("$.data.buckets[0].values.COUNT").value(1));
    }

    private void insertObject(String primaryKey, String properties, String updatedAt) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version,
                    created_at, updated_at
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, RANDOM_UUID(), ?, ?)
                """,
                PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, primaryKey,
                properties, properties, "a".repeat(64), updatedAt, updatedAt);
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
    }

    /** 与 RbacControllerTests 同样的做法:自建一个项目内 VIEWER,避免污染种子账号的角色。 */
    private void seedViewerMember() {
        deleteViewerMember();
        jdbcTemplate.update("""
                INSERT INTO user_account (id, username, display_name, email, status)
                VALUES (?, ?, 'Quiver Viewer', 'quiver-viewer@whartonto.local', 'ACTIVE')
                """, VIEWER_ID, VIEWER_USERNAME);
        TestAuth.setLocalPassword(jdbcTemplate, VIEWER_USERNAME, VIEWER_PASSWORD);
        jdbcTemplate.update("""
                INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'VIEWER')
                """, VIEWER_MEMBER_ID, PROJECT_ID, VIEWER_ID);
    }

    private void deleteViewerMember() {
        jdbcTemplate.update("DELETE FROM project_member WHERE id = ?", VIEWER_MEMBER_ID);
        // auth_session_audit 没有 ON DELETE CASCADE,必须先删,user_identity/local_credential 会级联
        jdbcTemplate.update("DELETE FROM auth_session_audit WHERE user_id = ?", VIEWER_ID);
        jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", VIEWER_ID);
    }
}
