package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import com.mgdaas.whartonto.integration.service.DataSourceSecretService;
import com.mgdaas.whartonto.runtime.service.FunnelWorker;
import com.mgdaas.whartonto.runtime.service.ObjectLinkResolver;
import com.mgdaas.whartonto.runtime.service.ObjectQueryService;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlFunnelAcceptanceTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SOURCE_ID = UUID.fromString("88000000-0000-0000-0000-000000000001");
    private static final UUID SNAPSHOT_ID = UUID.fromString("88000000-0000-0000-0000-000000000002");
    private static final UUID DATASET_ID = UUID.fromString("88000000-0000-0000-0000-000000000003");
    private static final UUID ID_FIELD_ID = UUID.fromString("88000000-0000-0000-0000-000000000004");
    private static final UUID NAME_FIELD_ID = UUID.fromString("88000000-0000-0000-0000-000000000005");
    private static final UUID PARENT_FIELD_ID = UUID.fromString("88000000-0000-0000-0000-000000000012");
    private static final UUID OPERATION_FIELD_ID = UUID.fromString("88000000-0000-0000-0000-000000000015");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("88000000-0000-0000-0000-000000000006");
    private static final UUID ID_PROPERTY_ID = UUID.fromString("88000000-0000-0000-0000-000000000007");
    private static final UUID NAME_PROPERTY_ID = UUID.fromString("88000000-0000-0000-0000-000000000008");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("88000000-0000-0000-0000-000000000009");
    private static final UUID MAPPING_ID = UUID.fromString("88000000-0000-0000-0000-000000000010");
    private static final UUID LINK_TYPE_ID = UUID.fromString("88000000-0000-0000-0000-000000000013");
    private static final UUID LINK_MAPPING_ID = UUID.fromString("88000000-0000-0000-0000-000000000014");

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
        registry.add("whartonto.runtime.funnel.enabled", () -> "false");
        registry.add("whartonto.integration.secrets.master-key", () -> "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSourceSecretService secretService;

    @Autowired
    private FunnelWorker worker;

    @Autowired
    private ObjectLinkResolver objectLinkResolver;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void seedHydrationContract() {
        jdbcTemplate.execute("TRUNCATE TABLE data_source, ontology_object_type, ontology_version, audit_event CASCADE");
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS staging");
        jdbcTemplate.execute("DROP TABLE IF EXISTS staging.acceptance_customers");
        jdbcTemplate.execute("""
                CREATE TABLE staging.acceptance_customers (
                    customer_id VARCHAR(64),
                    customer_name VARCHAR(128),
                    parent_customer_id VARCHAR(64)
                )
                """);

        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, external_ref_json, status, created_by)
                VALUES (?, ?, 'Acceptance staging', 'acceptance_staging', 'POSTGRES', CAST(? AS jsonb), '{}'::jsonb, 'ACTIVE', ?)
                """, SOURCE_ID, PROJECT_ID, dataSourceConfig(), ADMIN_ID);
        secretService.replaceSecrets(PROJECT_ID, SOURCE_ID, Map.of("password", postgres.getPassword()));
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}'::jsonb, ?)
                """, SNAPSHOT_ID, PROJECT_ID, SOURCE_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (
                    id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                    external_name, sync_mode, locator_json
                ) VALUES (?, ?, ?, ?, 'acceptance_customers', 'Acceptance customers', 'TABLE',
                    'staging.acceptance_customers', 'FULL_REFRESH',
                    '{"schema":"staging","table":"acceptance_customers"}'::jsonb)
                """, DATASET_ID, PROJECT_ID, SOURCE_ID, SNAPSHOT_ID);
        insertField(ID_FIELD_ID, "customer_id", "Customer ID", false, 1);
        insertField(NAME_FIELD_ID, "customer_name", "Customer name", true, 2);
        insertField(PARENT_FIELD_ID, "parent_customer_id", "Parent customer ID", true, 3);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (
                    id, project_id, code, name, primary_key_property, status, created_by
                ) VALUES (?, ?, 'acceptance_customer', 'Acceptance customer', 'customer_id', 'PUBLISHED', ?)
                """, OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        insertProperty(ID_PROPERTY_ID, "customer_id", "Customer ID", true, 1);
        insertProperty(NAME_PROPERTY_ID, "customer_name", "Customer name", true, 2);
        jdbcTemplate.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, 999, '{}'::jsonb, ?)
                """, ONTOLOGY_VERSION_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping (
                    id, project_id, dataset_id, object_type_id, name, status, schema_snapshot_id, created_by
                ) VALUES (?, ?, ?, ?, 'Acceptance mapping', 'ACTIVE', ?, ?)
                """, MAPPING_ID, PROJECT_ID, DATASET_ID, OBJECT_TYPE_ID, SNAPSHOT_ID, ADMIN_ID);
        insertMappingField(ID_FIELD_ID, ID_PROPERTY_ID, "PRIMARY_KEY");
        insertMappingField(NAME_FIELD_ID, NAME_PROPERTY_ID, "PROPERTY");
        jdbcTemplate.update("""
                INSERT INTO ontology_link_type (
                    id, project_id, code, name, source_object_type_id, target_object_type_id, cardinality, rule_json
                ) VALUES (?, ?, 'acceptance_parent', 'Parent customer', ?, ?, 'MANY_TO_ONE', '{}'::jsonb)
                """, LINK_TYPE_ID, PROJECT_ID, OBJECT_TYPE_ID, OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_link_mapping (
                    id, project_id, mapping_id, link_type_id, source_field_id, direction,
                    referenced_object_type_id, referenced_identity_property_id, orphan_policy
                ) VALUES (?, ?, ?, ?, ?, 'OUTGOING', ?, ?, 'DEFER')
                """, LINK_MAPPING_ID, PROJECT_ID, MAPPING_ID, LINK_TYPE_ID, PARENT_FIELD_ID, OBJECT_TYPE_ID, ID_PROPERTY_ID);
    }

    @Test
    void hydratesQueriesAndRepeatsIdempotentlyWithoutPublishingInvalidInput() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        double initialRequested = meterRegistry.counter("whartonto.funnel.runs.requested").count();
        double initialSucceeded = meterRegistry.counter(
                "whartonto.funnel.runs", "outcome", "succeeded", "error_code", "none"
        ).count();
        double initialFailed = meterRegistry.counter(
                "whartonto.funnel.runs", "outcome", "failed", "error_code", "FUNNEL_VALUE_INVALID"
        ).count();

        replaceStagingRows("Alpha", false);
        DirectHydration firstCommit = startDirectHydration(token);
        worker.poll();

        assertRun(firstCommit.funnelRunId(), "SUCCEEDED", 2, 0, 0, 0);
        assertThat(count("object_record")).isEqualTo(2);
        assertThat(count("object_change_log")).isEqualTo(2);
        assertThat(count("object_search_outbox")).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'FUNNEL_RUN_SUCCEEDED'",
                Integer.class
        )).isEqualTo(1);

        String page = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                        PROJECT_ID,
                        OBJECT_TYPE_ID
                ).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("C-001"))
                .andReturn().getResponse().getContentAsString();
        String objectKey = JsonPath.read(page, "$.data.items[0].objectKey");
        mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}",
                        PROJECT_ID,
                        OBJECT_TYPE_ID,
                        objectKey
                ).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.properties.customer_name").value("Alpha"));

        String advancedQuery = """
                {"objectTypeId":"%s","text":"Alpha","sort":[{"field":"primaryKey","direction":"ASC"}],"page":0,"size":50}
                """.formatted(OBJECT_TYPE_ID);
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf()).cookie(token).contentType(MediaType.APPLICATION_JSON).content(advancedQuery))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("C-001"));
        String setResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/object-sets", PROJECT_ID)
                        .with(csrf()).cookie(token).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alpha customers","mode":"STATIC","visibility":"PROJECT","query":%s}
                                """.formatted(advancedQuery)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String setId = JsonPath.read(setResponse, "$.data.id");
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-sets/{setId}/resolve", PROJECT_ID, setId)
                        .with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("C-001"));

        replaceStagingRows("Alpha", false);
        DirectHydration repeatedCommit = startDirectHydration(token);
        worker.poll();

        assertRun(repeatedCommit.funnelRunId(), "SUCCEEDED", 0, 0, 0, 2);
        assertThat(count("object_record")).isEqualTo(2);
        assertThat(count("object_change_log")).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'FUNNEL_RUN_SUCCEEDED'",
                Integer.class
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT MAX(object_version) FROM object_record WHERE object_type_id = ?",
                Long.class,
                OBJECT_TYPE_ID
        )).isEqualTo(1L);

        replaceStagingRows("Changed", true);
        DirectHydration failedCommit = startDirectHydration(token);
        worker.poll();

        assertRun(failedCommit.funnelRunId(), "FAILED", 0, 0, 0, 0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM funnel_run_object_candidate WHERE funnel_run_id = ?",
                Integer.class,
                failedCommit.funnelRunId()
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT effective_properties ->> 'customer_name' FROM object_record WHERE object_type_id = ? AND primary_key = 'C-001'",
                String.class,
                OBJECT_TYPE_ID
        )).isEqualTo("Alpha");
        assertThat(count("object_record")).isEqualTo(2);
        assertThat(count("object_change_log")).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM dataset_version WHERE version_no = 3 AND dataset_id = ?",
                String.class,
                DATASET_ID
        )).isEqualTo("COMMITTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT error_summary FROM funnel_run WHERE id = ?",
                String.class,
                failedCommit.funnelRunId()
        )).contains("customer_id").contains("row 3");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT payload_json ? 'errorSummary' FROM audit_event WHERE event_type = 'FUNNEL_RUN_FAILED' ORDER BY created_at DESC LIMIT 1",
                Boolean.class
        )).isFalse();
        String retryResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs/{datasetVersionId}/retry",
                        PROJECT_ID,
                        MAPPING_ID,
                        failedCommit.versionId()
                ).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mappingId").value(MAPPING_ID.toString()))
                .andExpect(jsonPath("$.data.datasetVersion.id").value(failedCommit.versionId().toString()))
                .andExpect(jsonPath("$.data.datasetVersion.status").value("HYDRATING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.attemptNo").value(2))
                .andReturn().getResponse().getContentAsString();
        UUID retryRun = UUID.fromString(JsonPath.read(retryResponse, "$.data.latestFunnelRun.id"));
        worker.poll();

        assertRun(retryRun, "FAILED", 0, 0, 0, 0);
        assertThat(meterRegistry.counter("whartonto.funnel.runs.requested").count() - initialRequested).isEqualTo(4.0);
        assertThat(meterRegistry.counter(
                "whartonto.funnel.runs", "outcome", "succeeded", "error_code", "none"
        ).count() - initialSucceeded).isEqualTo(2.0);
        assertThat(meterRegistry.counter(
                "whartonto.funnel.runs", "outcome", "failed", "error_code", "FUNNEL_VALUE_INVALID"
        ).count() - initialFailed).isEqualTo(2.0);
    }

    @Test
    void directMappingHydrationPublishesObjects() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        replaceStagingRows("Alpha", false);

        DirectHydration first = startDirectHydration(token);

        worker.poll();

        mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs",
                        PROJECT_ID, MAPPING_ID
                ).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(first.versionId().toString()))
                .andExpect(jsonPath("$.data[0].datasetVersion.status").value("CONSUMED"))
                .andExpect(jsonPath("$.data[0].latestFunnelRun.createdCount").value(2));

        assertThat(count("object_record")).isEqualTo(2);

        replaceStagingRows("Alpha", false);
        DirectHydration repeated = startDirectHydration(token);
        worker.poll();

        mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs",
                        PROJECT_ID, MAPPING_ID
                ).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(repeated.versionId().toString()))
                .andExpect(jsonPath("$.data[0].datasetVersion.status").value("CONSUMED"))
                .andExpect(jsonPath("$.data[0].latestFunnelRun.createdCount").value(0))
                .andExpect(jsonPath("$.data[0].latestFunnelRun.unchangedCount").value(2));

        assertThat(count("object_record")).isEqualTo(2);
    }

    @Test
    void directDeltaHydrationUsesPredecessorAndAppliesUpsertsAndDeletes() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        configureDeltaMapping();
        replaceDeltaRows("Alpha", "UPSERT", "Beta", "UPSERT");

        DirectHydration first = startDirectHydration(token);
        worker.poll();
        assertRun(first.funnelRunId(), "SUCCEEDED", 2, 0, 0, 0);

        replaceDeltaRows("Changed", "UPSERT", "Beta", "DELETE");
        String response = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs",
                        PROJECT_ID, MAPPING_ID
                ).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion.batchMode").value("UPSERT_DELTA"))
                .andExpect(jsonPath("$.data.datasetVersion.predecessorVersionId").value(first.versionId().toString()))
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        DirectHydration second = new DirectHydration(
                UUID.fromString(JsonPath.read(response, "$.data.id")),
                UUID.fromString(JsonPath.read(response, "$.data.latestFunnelRun.id"))
        );

        worker.poll();

        assertRun(second.funnelRunId(), "SUCCEEDED", 0, 1, 1, 0);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_record WHERE deleted_at IS NULL", Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_record WHERE primary_key = 'C-002' AND deleted_at IS NOT NULL", Integer.class
        )).isOne();
    }

    @Test
    void publishesLateLinksAndRemovesStaleLinksOnFullRefresh() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        replaceStagingRowsWithParents("C-001", "C-999");
        DirectHydration immediate = startDirectHydration(token);
        worker.poll();

        assertThat(count("object_link")).isEqualTo(1);
        assertThat(count("unresolved_object_link")).isEqualTo(1);
        assertRunLinks(immediate.funnelRunId(), 2, 1, 0);

        insertLateTargetObject(immediate.versionId());
        objectLinkResolver.poll();
        assertThat(countByValue("unresolved_object_link", "status", "PENDING")).isEqualTo(0);
        assertThat(count("object_link")).isEqualTo(2);
        assertThat(countByValue("object_link_change_log", "change_type", "CREATED")).isEqualTo(2);
        String firstKey = ObjectQueryService.encodeObjectKey("C-001");
        String lateKey = ObjectQueryService.encodeObjectKey("C-999");
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                firstKey
                        )
                        .param("direction", "OUTGOING")
                        .param("linkTypeId", LINK_TYPE_ID.toString())
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].direction").value("OUTGOING"))
                .andExpect(jsonPath("$.data.items[0].linkTypeId").value(LINK_TYPE_ID.toString()))
                .andExpect(jsonPath("$.data.items[0].neighbor.primaryKey").value("C-001"))
                .andExpect(jsonPath("$.data.items[0].neighbor.objectKey").value(firstKey));
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                lateKey
                        )
                        .param("direction", "INCOMING")
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$.data.items[0].neighbor.primaryKey").value("C-002"));
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                firstKey
                        )
                        .param("direction", "BOTH")
                        .param("page", "1")
                        .param("size", "1")
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(1));

        replaceStagingRowsWithParents("C-001", "C-999");
        DirectHydration repeated = startDirectHydration(token);
        worker.poll();
        assertRunLinks(repeated.funnelRunId(), 2, 0, 0);
        assertThat(count("object_link")).isEqualTo(2);
        assertThat(countByValue("object_link_change_log", "change_type", "CREATED")).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_link WHERE source_version = ?",
                Integer.class,
                repeated.versionId()
        )).isEqualTo(2);

        replaceStagingRowsWithParents(null, null);
        jdbcTemplate.update("INSERT INTO staging.acceptance_customers VALUES ('C-999', 'Late', NULL)");
        DirectHydration stale = startDirectHydration(token);
        worker.poll();
        assertRunLinks(stale.funnelRunId(), 0, 0, 2);
        assertThat(count("object_link")).isEqualTo(0);
        assertThat(countByValue("object_link_change_log", "change_type", "DELETED")).isEqualTo(2);
    }

    private void replaceStagingRows(String firstCustomerName, boolean includeInvalidRow) {
        jdbcTemplate.execute("TRUNCATE TABLE staging.acceptance_customers");
        jdbcTemplate.update(
                "INSERT INTO staging.acceptance_customers VALUES ('C-001', ?, NULL), ('C-002', 'Beta', NULL)",
                firstCustomerName
        );
        if (includeInvalidRow) {
            jdbcTemplate.update("INSERT INTO staging.acceptance_customers VALUES (NULL, 'Invalid', NULL)");
        }
    }

    private void replaceStagingRowsWithParents(String firstParent, String secondParent) {
        jdbcTemplate.execute("TRUNCATE TABLE staging.acceptance_customers");
        jdbcTemplate.update(
                "INSERT INTO staging.acceptance_customers VALUES ('C-001', 'Alpha', ?), ('C-002', 'Beta', ?)",
                firstParent, secondParent
        );
    }

    private DirectHydration startDirectHydration(jakarta.servlet.http.Cookie token) throws Exception {
        String response = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs",
                        PROJECT_ID, MAPPING_ID
                ).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        return new DirectHydration(
                UUID.fromString(JsonPath.read(response, "$.data.id")),
                UUID.fromString(JsonPath.read(response, "$.data.latestFunnelRun.id"))
        );
    }

    private void configureDeltaMapping() {
        jdbcTemplate.execute("ALTER TABLE staging.acceptance_customers ADD COLUMN operation VARCHAR(16)");
        insertField(OPERATION_FIELD_ID, "operation", "Operation", false, 4);
        jdbcTemplate.update("UPDATE ontology_mapping SET operation_field_id = ? WHERE id = ?", OPERATION_FIELD_ID, MAPPING_ID);
    }

    private void replaceDeltaRows(
            String firstName, String firstOperation, String secondName, String secondOperation
    ) {
        jdbcTemplate.execute("TRUNCATE TABLE staging.acceptance_customers");
        jdbcTemplate.update(
                "INSERT INTO staging.acceptance_customers (customer_id, customer_name, parent_customer_id, operation) "
                        + "VALUES ('C-001', ?, NULL, ?), ('C-002', ?, NULL, ?)",
                firstName, firstOperation, secondName, secondOperation
        );
    }

    private void insertLateTargetObject(UUID sourceVersion) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, source_version
                ) VALUES (?, ?, ?, ?, 'C-999',
                    '{"customer_id":"C-999","customer_name":"Late"}'::jsonb,
                    '{"customer_id":"C-999","customer_name":"Late"}'::jsonb,
                    repeat('0', 64), ?)
                """, UUID.randomUUID(), PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, sourceVersion);
    }

    private void assertRun(UUID runId, String status, long created, long updated, long deleted, long unchanged) {
        Map<String, Object> run = jdbcTemplate.queryForMap(
                "SELECT status, created_count, updated_count, deleted_count, unchanged_count, error_code, error_summary "
                        + "FROM funnel_run WHERE id = ?",
                runId
        );
        assertThat(run.get("status")).as("funnel run %s", run).isEqualTo(status);
        assertThat(((Number) run.get("created_count")).longValue()).isEqualTo(created);
        assertThat(((Number) run.get("updated_count")).longValue()).isEqualTo(updated);
        assertThat(((Number) run.get("deleted_count")).longValue()).isEqualTo(deleted);
        assertThat(((Number) run.get("unchanged_count")).longValue()).isEqualTo(unchanged);
    }

    private void assertRunLinks(UUID runId, long candidates, long created, long deleted) {
        Map<String, Object> run = jdbcTemplate.queryForMap(
                "SELECT link_candidate_count, link_created_count, link_deleted_count, "
                        + "(SELECT COUNT(*) FROM object_link) AS active_links, "
                        + "(SELECT COUNT(*) FROM object_link_change_log WHERE change_type = 'DELETED') AS deleted_events "
                        + "FROM funnel_run WHERE id = ?", runId);
        assertThat(((Number) run.get("link_candidate_count")).longValue()).as("link run %s", run).isEqualTo(candidates);
        assertThat(((Number) run.get("link_created_count")).longValue()).as("link run %s", run).isEqualTo(created);
        assertThat(((Number) run.get("link_deleted_count")).longValue()).as("link run %s", run).isEqualTo(deleted);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private int countByValue(String table, String column, String value) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value);
    }

    private void insertField(UUID id, String code, String name, boolean nullable, int ordinal) {
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal
                ) VALUES (?, ?, ?, ?, ?, ?, 'STRING', ?, ?)
                """, id, PROJECT_ID, DATASET_ID, SNAPSHOT_ID, code, name, nullable, ordinal);
    }

    private void insertProperty(UUID id, String code, String name, boolean required, int sortOrder) {
        jdbcTemplate.update("""
                INSERT INTO ontology_property (
                    id, project_id, object_type_id, code, name, data_type, required, rule_json, sort_order
                ) VALUES (?, ?, ?, ?, ?, 'string', ?, '{}'::jsonb, ?)
                """, id, PROJECT_ID, OBJECT_TYPE_ID, code, name, required, sortOrder);
    }

    private void insertMappingField(UUID sourceFieldId, UUID targetPropertyId, String role) {
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_field (
                    id, project_id, mapping_id, source_field_id, target_property_id, field_role
                ) VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), PROJECT_ID, MAPPING_ID, sourceFieldId, targetPropertyId, role);
    }

    private String dataSourceConfig() {
        return """
                {"host":"%s","port":%d,"database":"%s","username":"%s","sslMode":"disable"}
                """.formatted(postgres.getHost(), postgres.getMappedPort(5432), postgres.getDatabaseName(), postgres.getUsername());
    }

    private record DirectHydration(UUID versionId, UUID funnelRunId) {
    }
}
