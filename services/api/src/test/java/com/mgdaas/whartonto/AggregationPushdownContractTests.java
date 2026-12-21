package com.mgdaas.whartonto;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.service.PostgresObjectAggregateGateway;
import com.mgdaas.whartonto.analysis.sql.AggregationEngineRouter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.ObjectQueryValidator;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class AggregationPushdownContractTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("87000000-0000-0000-0000-000000000001");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("87000000-0000-0000-0000-000000000002");
    private static final UUID DATA_SOURCE_ID = UUID.fromString("87000000-0000-0000-0000-000000000003");
    private static final UUID SCHEMA_SNAPSHOT_ID = UUID.fromString("87000000-0000-0000-0000-000000000004");
    private static final UUID DATASET_ID = UUID.fromString("87000000-0000-0000-0000-000000000005");
    private static final UUID DATASET_VERSION_ID = UUID.fromString("87000000-0000-0000-0000-000000000006");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("whartonto")
            .withUsername("whartonto")
            .withPassword("whartonto_dev");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("whartonto.auth.session.store", () -> "memory");
    }

    @Autowired private AggregationEngineRouter router;
    @Autowired private PostgresObjectAggregateGateway memoryGateway;
    @Autowired private AggregationValidator aggregationValidator;
    @Autowired private ObjectQueryValidator objectQueryValidator;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seed() {
        deleteFixtures();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type
                    (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'contract_order', 'Contract Order', 'order_id', 'ACTIVE', ?)
                """, OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        insertProperty("order_id", "string");
        insertProperty("status", "string");
        insertProperty("level", "string");
        insertProperty("name", "string");
        insertProperty("amount", "number");
        insertProperty("paid_at", "date");
        insertProperty("channel", "string");
        insertProperty("flag", "boolean");
        jdbcTemplate.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, 1, '{}'::jsonb, ?)
                """, ONTOLOGY_VERSION_ID, PROJECT_ID, ADMIN_ID);
        seedDatasetChain();

        LocalDateTime now = LocalDateTime.now();
        // 7 天 / 400 天前各一条，供 timeWindow 用例
        insertRecord("A-1", "{\"status\":\"ACTIVE\",\"level\":\"VIP\",\"name\":\"Alpha\",\"amount\":100,\"channel\":\"WEB\",\"flag\":true,\"paid_at\":\"" + LocalDate.now().minusDays(3) + "\"}", now.minusDays(3));
        insertRecord("A-2", "{\"status\":\"ACTIVE\",\"level\":\"VIP\",\"name\":\"Alpha Two\",\"amount\":250.5,\"channel\":\"APP\",\"flag\":false,\"paid_at\":\"" + LocalDate.now().minusDays(2) + "\"}", now.minusDays(2));
        insertRecord("B-1", "{\"status\":\"CLOSED\",\"level\":\"NORMAL\",\"name\":\"beta\",\"amount\":50,\"channel\":\"WEB\",\"flag\":true,\"paid_at\":\"" + LocalDate.now().minusDays(10) + "\"}", now.minusDays(10));
        insertRecord("B-2", "{\"status\":\"CLOSED\",\"level\":\"NORMAL\",\"name\":\"gamma\",\"amount\":null,\"flag\":false}", now.minusDays(400));
        // 缺失 status / object 值 status，覆盖 (missing) 桶与 GROUP_BY skip
        insertRecord("C-1", "{\"name\":\"delta\",\"amount\":10}", now.minusDays(1));
        insertRecord("C-2", "{\"status\":{\"nested\":1},\"name\":\"epsilon\",\"amount\":20}", now.minusDays(1));
    }

    @AfterEach
    void cleanup() {
        deleteFixtures();
    }

    @Test
    void countWithoutGroupMatchesMemoryEngine() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null),
                        new AggregationMetric("AVG", "amount", null, null)),
                null, null, null)));
    }

    @Test
    void propertyBucketsMatchMemoryEngineIncludingMissingAndSkip() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 60, null)));
    }

    @Test
    void propertyBucketTruncationMatchesTopSemantics() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 1, null)));
    }

    @Test
    void propertyBucketWithoutCountMetricMatchesKeyOrdering() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("SUM", "amount", null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 60, null)));
    }

    @Test
    void dateBucketsOnSystemTimestampMatchIncludingWeekAndMonth() {
        for (String interval : List.of("DAY", "WEEK", "MONTH")) {
            assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                    List.of(new AggregationMetric("COUNT", null, null, null)),
                    new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, interval), 60, null)));
        }
    }

    @Test
    void dateBucketOnDeclaredDateMatches() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "paid_at", null, "DAY"), 60, null)));
    }

    @Test
    void dateBucketLatestTruncationMatches() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "paid_at", null, "DAY"), 1, null)));
    }

    @Test
    void filtersWithMissingValueSemanticsMatch() {
        for (String operator : List.of("EQ", "NE", "GT", "GTE", "LT", "LTE")) {
            assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                    where(operator, "amount", 60), List.of(new AggregationMetric("COUNT", null, null, null)),
                    null, null, null)));
        }
    }

    @Test
    void textAndLikeOperatorsMatch() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                where("CONTAINS", "name", "ALPHA"),
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)));
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                where("IN", "level", List.of("VIP", "NORMAL")),
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)));
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                where("EXISTS", "paid_at", null),
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)));
    }

    @Test
    void nestedWhereGroupsMatch() {
        var or = new com.mgdaas.whartonto.runtime.query.QueryExpression("GROUP", "OR", null, null,
                List.of(predicate("EQ", "level", "VIP"), predicate("EQ", "status", "CLOSED")));
        var where = new com.mgdaas.whartonto.runtime.query.QueryExpression("GROUP", "AND", null, null,
                List.of(or, new com.mgdaas.whartonto.runtime.query.QueryExpression("GROUP", "NOT", null, null,
                        List.of(predicate("CONTAINS", "name", "beta")))));

        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                new ObjectQueryRequest(OBJECT_TYPE_ID, null, where, null, 0, 50),
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)));
    }

    @Test
    void textSearchMatchesMemoryEngine() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID,
                new ObjectQueryRequest(OBJECT_TYPE_ID, "alpha", null, null, 0, 50),
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)));
    }

    @Test
    void systemTimeWindowMatches() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null,
                new AggregationTimeWindow("updatedAt", "DAY", "30d"))));
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null,
                new AggregationTimeWindow("updatedAt", "DAY", "qtd"))));
    }

    @Test
    void declaredDateTimeWindowMatches() {
        AggregationRequest request = new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null)), null, null,
                new AggregationTimeWindow("paid_at", "DAY", "30d"));

        assertEquivalent(execute(request));
    }

    @Test
    void conditionalCountAndSkippedValuesMatch() {
        assertEquivalent(execute(new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("CONDITIONAL_COUNT", "amount", "GT", 100),
                        new AggregationMetric("SUM", "amount", null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 60, null)));
    }

    @Test
    void sqlEngineAggregatesBeyondMemoryCandidateCap() {
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version,
                    created_at, updated_at)
                SELECT gen_random_uuid(), ?, ?, ?, 'VOL-' || g,
                       jsonb_build_object('status', CASE WHEN g % 2 = 0 THEN 'ACTIVE' ELSE 'CLOSED' END,
                                          'amount', g),
                       jsonb_build_object('status', CASE WHEN g % 2 = 0 THEN 'ACTIVE' ELSE 'CLOSED' END,
                                          'amount', g),
                       repeat('a', 64), 1, ?, now(), now()
                FROM generate_series(1, 10050) AS g
                """, PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, DATASET_VERSION_ID);

        AggregationRequest request = new AggregationRequest(OBJECT_TYPE_ID, null,
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 60, null);
        AggregationResult pushdown = executeThroughRouter(request);
        assertThat(pushdown.objectCount()).isEqualTo(10_050L);
        assertThat(pushdown.buckets()).hasSize(2);
        assertThat(pushdown.buckets().getFirst().values()).containsEntry("COUNT", 5_025L);

        assertThatThrownBy(() -> executeThroughMemory(request))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo("OBJECT_QUERY_TOO_BROAD");
    }

    // ---- helpers ----

    private record Comparison(AggregationResult memory, AggregationResult pushdown) {
    }

    /** 同一请求分别跑内存与 SQL 引擎；用例用 {@code assertEquivalent(execute(request))} 断言逐字段一致。 */
    private Comparison execute(AggregationRequest request) {
        return new Comparison(executeThroughMemory(request), executeThroughRouter(request));
    }

    private AggregationResult executeThroughRouter(AggregationRequest request) {
        AggregationValidator.ValidatedAggregation validated = aggregationValidator
                .validate(PROJECT_ID, request);
        ValidatedObjectQuery where = request.where() == null ? null
                : objectQueryValidator.validate(PROJECT_ID, request.where());
        return router.aggregate(PROJECT_ID, request.objectTypeId(), validated, where);
    }

    private AggregationResult executeThroughMemory(AggregationRequest request) {
        AggregationValidator.ValidatedAggregation validated = aggregationValidator
                .validate(PROJECT_ID, request);
        ValidatedObjectQuery where = request.where() == null ? null
                : objectQueryValidator.validate(PROJECT_ID, request.where());
        return memoryGateway.aggregate(PROJECT_ID, request.objectTypeId(), validated, where);
    }

    private void assertEquivalent(Comparison comparison) {
        assertEquivalent(comparison.memory(), comparison.pushdown());
    }

    private void assertEquivalent(AggregationResult expected, AggregationResult actual) {
        assertThat(actual.objectCount()).isEqualTo(expected.objectCount());
        assertThat(actual.truncated()).isEqualTo(expected.truncated());
        assertThat(actual.truncatedEnd()).isEqualTo(expected.truncatedEnd());
        assertThat(actual.skippedValues()).isEqualTo(expected.skippedValues());
        assertThat(actual.buckets()).hasSize(expected.buckets().size());
        for (int index = 0; index < expected.buckets().size(); index++) {
            AggregationResult.AggregationBucket expectedBucket = expected.buckets().get(index);
            AggregationResult.AggregationBucket actualBucket = actual.buckets().get(index);
            assertThat(actualBucket.key()).isEqualTo(expectedBucket.key());
            assertThat(actualBucket.values().keySet()).isEqualTo(expectedBucket.values().keySet());
            for (String key : expectedBucket.values().keySet()) {
                assertNumberEquals(expectedBucket.values().get(key), actualBucket.values().get(key), key);
            }
        }
    }

    private void assertNumberEquals(Object expected, Object actual, String key) {
        if (expected == null || actual == null) {
            assertThat(actual).as("metric %s", key).isEqualTo(expected);
            return;
        }
        assertThat(actual).as("metric %s", key).isInstanceOf(Number.class);
        assertThat(new BigDecimal(actual.toString()).compareTo(new BigDecimal(expected.toString())))
                .as("metric %s expected %s but was %s", key, expected, actual)
                .isZero();
    }

    private void seedDatasetChain() {
        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type)
                VALUES (?, ?, 'contract source', 'contract_source', 'POSTGRESQL')
                """, DATA_SOURCE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json)
                VALUES (?, ?, ?, '{}'::jsonb)
                """, SCHEMA_SNAPSHOT_ID, PROJECT_ID, DATA_SOURCE_ID);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (id, project_id, data_source_id, schema_snapshot_id,
                                          code, name, external_name)
                VALUES (?, ?, ?, ?, 'contract_dataset', 'Contract Dataset', 'contract_dataset')
                """, DATASET_ID, PROJECT_ID, DATA_SOURCE_ID, SCHEMA_SNAPSHOT_ID);
        jdbcTemplate.update("""
                INSERT INTO dataset_version (id, project_id, dataset_id, version_no, schema_snapshot_id,
                                             status, data_locator_json)
                VALUES (?, ?, ?, 1, ?, 'CONSUMED', '{}'::jsonb)
                """, DATASET_VERSION_ID, PROJECT_ID, DATASET_ID, SCHEMA_SNAPSHOT_ID);
    }

    private void insertProperty(String code, String dataType) {
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, false, 0)
                """, PROJECT_ID, OBJECT_TYPE_ID, code, code, dataType);
    }

    private void insertRecord(String primaryKey, String properties, LocalDateTime updatedAt) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version,
                    created_at, updated_at)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, 1, ?, ?, ?)
                """, PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, primaryKey,
                properties, properties, "a".repeat(64), DATASET_VERSION_ID, updatedAt, updatedAt);
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ONTOLOGY_VERSION_ID);
        jdbcTemplate.update("DELETE FROM dataset_version WHERE id = ?", DATASET_VERSION_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE id = ?", DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", SCHEMA_SNAPSHOT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", DATA_SOURCE_ID);
    }

    private com.mgdaas.whartonto.runtime.query.QueryExpression predicate(
            String operator, String property, Object value) {
        com.fasterxml.jackson.databind.JsonNode node = value == null ? null
                : new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(value);
        return new com.mgdaas.whartonto.runtime.query.QueryExpression(
                "PREDICATE", operator, property, node, List.of());
    }

    private ObjectQueryRequest where(String operator, String property, Object value) {
        return new ObjectQueryRequest(OBJECT_TYPE_ID, null,
                predicate(operator, property, value), null, 0, 50);
    }
}
