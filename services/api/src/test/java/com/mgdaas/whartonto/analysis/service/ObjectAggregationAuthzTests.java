package com.mgdaas.whartonto.analysis.service;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.runtime.api.CreateObjectSetRequest;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.service.ObjectSetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-38 Task 6: 聚合分析数据级授权（H2 集成测试，走内存引擎路径）。
 * 1) metrics/groupBy/where/timeWindow 引用 View-DENY 属性 ⇒ PROPERTY_NOT_ACCESSIBLE（fail-fast，不静默算错统计）；
 * 2) 候选查询注入行过滤谓词 ⇒ 不可见行不进统计（COUNT/SUM）；
 * 3) 类型被拒 ⇒ ONTOLOGY_OBJECT_TYPE_NOT_FOUND（与"不存在"不可区分）；
 * 4) unrestricted 用户（PROJECT_ADMIN）零行为变化；
 * 5) AnalysisContextService STATIC 集成员计数按查看者画像过滤。
 */
@SpringBootTest
@ActiveProfiles("test")
class ObjectAggregationAuthzTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(ADMIN_USER_ID, "admin", "Admin", "a@t.cn", 0);
    private static final CurrentUser ANALYST = new CurrentUser(ANALYST_USER_ID, "analyst", "Analyst", "a@t.cn", 0);

    @Autowired
    private ObjectAggregationService aggregationService;
    @Autowired
    private ObjectSetService objectSetService;
    @Autowired
    private AnalysisContextService contextService;
    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID projectId;
    private UUID objectTypeId;
    private UUID markingId;

    /** A(标记,100) / B(无标记,100) / C(无标记,50):受限用户 COUNT=2、SUM=150。 */
    private static final String ROW_A = "{\"kind\":\"order\",\"status\":\"ACTIVE\",\"amount\":100,\"secret_amount\":100,\"secret_date\":\"2026-01-01\"}";
    private static final String ROW_C = "{\"kind\":\"order\",\"status\":\"CLOSED\",\"amount\":50,\"secret_amount\":50,\"secret_date\":\"2026-01-01\"}";

    @BeforeEach
    void seedIsolatedProject() {
        projectId = UUID.randomUUID();
        objectTypeId = UUID.randomUUID();
        markingId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '聚合授权测试项目', 'aggregation authz 隔离项目', 'ACTIVE', ?)
                """, projectId, "agg-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'PROJECT_ADMIN')",
                UUID.randomUUID(), projectId, ADMIN_USER_ID
        );
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'ANALYST')",
                UUID.randomUUID(), projectId, ANALYST_USER_ID
        );
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, 'orders', 'Orders', 'ACTIVE', ?)
                """, objectTypeId, projectId, ADMIN_USER_ID);
        // 可见属性 status(string)/amount(number);受限属性 secret_amount(number)/secret_date(date)/secret_status(string)
        insertProperty("status", "STRING");
        insertProperty("amount", "NUMBER");
        insertPropertyViewDenyGrant(ANALYST_USER_ID, insertProperty("secret_amount", "NUMBER"));
        insertPropertyViewDenyGrant(ANALYST_USER_ID, insertProperty("secret_date", "DATE"));
        insertPropertyViewDenyGrant(ANALYST_USER_ID, insertProperty("secret_status", "STRING"));

        jdbcTemplate.update("""
                INSERT INTO security_marking (id, project_id, code, name, created_by)
                VALUES (?, ?, 'LEVEL_A', 'Level A', ?)
                """, markingId, projectId, ADMIN_USER_ID);

        insertObject("A", ROW_A, markingId);
        insertObject("B", ROW_A, null);
        insertObject("C", ROW_C, null);

        // 全集 clearance ⇒ 行过滤不生效,隔离验证"属性可引用校验"本身
        insertClearance(ANALYST_USER_ID, markingId);
    }

    @AfterEach
    void dropIsolatedProject() {
        CurrentUserContext.clear();
        evaluator.evictProject(projectId);
        jdbcTemplate.update("DELETE FROM object_set_member WHERE object_set_id IN (SELECT id FROM object_set WHERE project_id = ?)", projectId);
        jdbcTemplate.update("DELETE FROM analysis_context WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_set WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @Test
    void metricPropertyDeniedFailsFastAsPropertyNotAccessible() {
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("SUM", "secret_amount", null, null)),
                        null, null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_amount");
    }

    @Test
    void conditionalCountOnDeniedPropertyFailsFast() {
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("CONDITIONAL_COUNT", "secret_amount", "GT", 10)),
                        null, null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_amount");
    }

    @Test
    void groupByDeniedPropertyFailsFastAsPropertyNotAccessible() {
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("COUNT", null, null, null)),
                        new AggregationGroupBy("PROPERTY", "secret_status", null, null),
                        null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_status");
    }

    @Test
    void wherePredicateOnDeniedPropertyFailsFastAsPropertyNotAccessible() {
        CurrentUserContext.set(ANALYST);

        ObjectQueryRequest where = new ObjectQueryRequest(objectTypeId, null,
                new QueryExpression("PREDICATE", "EXISTS", "secret_amount", null, List.of()),
                null, 0, 50);
        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, where,
                        List.of(new AggregationMetric("COUNT", null, null, null)),
                        null, null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_amount");
    }

    @Test
    void dateBucketOnDeniedDatePropertyFailsFast() {
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("COUNT", null, null, null)),
                        new AggregationGroupBy("DATE_BUCKET", "secret_date", null, "DAY"),
                        null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_date");
    }

    @Test
    void timeWindowOnDeniedDatePropertyFailsFast() {
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("COUNT", null, null, null)),
                        null, null,
                        new AggregationTimeWindow("secret_date", "DAY", "30d"))));

        assertThat(exception.getErrorCode()).isEqualTo("PROPERTY_NOT_ACCESSIBLE");
        assertThat(exception.getMessage()).contains("secret_date");
    }

    @Test
    void rowFilteringExcludesInvisibleRowsFromCountAndSum() {
        revokeAnalystClearance();

        CurrentUserContext.set(ANALYST);
        AggregationResult result = aggregationService.aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(
                        new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                null, null, null));

        assertThat(result.objectCount()).isEqualTo(2L);
        assertThat(((Number) result.buckets().getFirst().values().get("COUNT")).longValue()).isEqualTo(2L);
        assertThat(((Number) result.buckets().getFirst().values().get("SUM_amount")).longValue()).isEqualTo(150L);
    }

    @Test
    void rowFilteringExcludesInvisibleRowsFromGroupBuckets() {
        revokeAnalystClearance();

        CurrentUserContext.set(ANALYST);
        AggregationResult result = aggregationService.aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null),
                null, null));

        // A(标记)不可见 ⇒ ACTIVE 只剩 B;C 为 CLOSED
        assertThat(result.buckets()).extracting(b -> b.key()).containsExactly("ACTIVE", "CLOSED");
        assertThat(((Number) result.buckets().get(0).values().get("COUNT")).longValue()).isEqualTo(1L);
        assertThat(((Number) result.buckets().get(1).values().get("COUNT")).longValue()).isEqualTo(1L);
    }

    @Test
    void deniedTypeIsHiddenAsObjectTypeNotFound() {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, ?, NULL, NULL, 'OBJECT_TYPE_DENY', ?)
                """, UUID.randomUUID(), projectId, ANALYST_USER_ID, objectTypeId, ADMIN_USER_ID);
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> aggregationService.aggregate(projectId, new AggregationRequest(
                        objectTypeId, null,
                        List.of(new AggregationMetric("COUNT", null, null, null)),
                        null, null, null)));

        assertThat(exception.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND");
    }

    @Test
    void unrestrictedUserSeesAllRowsUnfiltered() {
        CurrentUserContext.set(ADMIN);

        AggregationResult result = aggregationService.aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(
                        new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                null, null, null));

        assertThat(result.objectCount()).isEqualTo(3L);
        assertThat(((Number) result.buckets().getFirst().values().get("SUM_amount")).longValue()).isEqualTo(250L);
    }

    @Test
    void staticAnalysisContextFiltersInvisibleMembersForRestrictedViewer() {
        // admin 创建 STATIC 集(3 成员含标记行 A);analyst(零 clearance)创建分析上下文 ⇒ hitCount 只算可见成员
        CurrentUserContext.set(ADMIN);
        var created = objectSetService.create(projectId, new CreateObjectSetRequest(
                "authz-static", null, "STATIC", "PROJECT",
                new ObjectQueryRequest(objectTypeId, null, null, null, null, null)
        ));
        try {
            revokeAnalystClearance();
            CurrentUserContext.set(ANALYST);

            var summary = contextService.create(projectId,
                    new com.mgdaas.whartonto.analysis.api.CreateAnalysisContextRequest("OBJECT_SET", created.id(), null));

            assertThat(summary.summary().path("hitCount").asLong()).isEqualTo(2L);
        } finally {
            CurrentUserContext.set(ADMIN);
            objectSetService.delete(projectId, created.id());
        }
    }

    // ---- helpers ----

    private void revokeAnalystClearance() {
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ? AND user_id = ?",
                projectId, ANALYST_USER_ID);
    }

    private UUID insertProperty(String code, String dataType) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, projectId, objectTypeId, code, code, dataType);
        return id;
    }

    private void insertPropertyViewDenyGrant(UUID userId, UUID propertyId) {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, NULL, ?, NULL, 'PROPERTY_VIEW_DENY', ?)
                """, UUID.randomUUID(), projectId, userId, propertyId, ADMIN_USER_ID);
    }

    private void insertClearance(UUID userId, UUID markingId) {
        jdbcTemplate.update("""
                INSERT INTO member_marking_clearance (id, project_id, user_id, marking_id, granted_by)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, userId, markingId, ADMIN_USER_ID);
    }

    private void insertObject(String primaryKey, String properties, UUID objectMarkingId) {
        UUID objectId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, ?)
                """,
                objectId, projectId, objectTypeId, UUID.randomUUID(), primaryKey,
                properties, properties, "a".repeat(64), UUID.randomUUID());
        if (objectMarkingId != null) {
            jdbcTemplate.update("""
                    INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source, created_by)
                    VALUES (?, ?, ?, ?, 'MANUAL', ?)
                    """, UUID.randomUUID(), projectId, objectId, objectMarkingId, ADMIN_USER_ID);
        }
    }
}
