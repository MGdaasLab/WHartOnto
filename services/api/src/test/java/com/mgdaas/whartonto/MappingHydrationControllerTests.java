package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MappingHydrationControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String SOURCE_ID = "85000000-0000-0000-0000-000000000001";
    private static final String SNAPSHOT_ID = "85000000-0000-0000-0000-000000000002";
    private static final String DATASET_ID = "85000000-0000-0000-0000-000000000003";
    private static final String FIELD_ID = "85000000-0000-0000-0000-000000000004";
    private static final String OPERATION_FIELD_ID = "85000000-0000-0000-0000-000000000005";
    private static final String OBJECT_TYPE_ID = "85000000-0000-0000-0000-000000000006";
    private static final String PROPERTY_ID = "85000000-0000-0000-0000-000000000007";
    private static final String ONTOLOGY_VERSION_ID = "85000000-0000-0000-0000-000000000008";
    private static final String ACTIVE_MAPPING_ID = "85000000-0000-0000-0000-000000000009";
    private static final String DRAFT_MAPPING_ID = "85000000-0000-0000-0000-000000000010";
    private static final String OTHER_ACTIVE_MAPPING_ID = "85000000-0000-0000-0000-000000000013";
    private static final String DIRECT_RUNS_PATH = "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        deleteFixtures();
        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, external_ref_json, status, created_by)
                VALUES (?, ?, 'Hydration staging', 'hydration_staging', 'POSTGRES', '{}', '{}', 'ACTIVE', ?)
                """, SOURCE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', ?)
                """, SNAPSHOT_ID, PROJECT_ID, SOURCE_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type, external_name, sync_mode, locator_json)
                VALUES (?, ?, ?, ?, 'customers', 'Customers', 'TABLE', 'staging.customers', 'FULL_REFRESH',
                    '{"schema":"staging","table":"customers"}' FORMAT JSON)
                """, DATASET_ID, PROJECT_ID, SOURCE_ID, SNAPSHOT_ID);
        insertField(FIELD_ID, "customer_id", 1);
        insertField(OPERATION_FIELD_ID, "operation", 2);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'customer', 'Customer', 'customer_id', 'ACTIVE', ?)
                """, OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, rule_json)
                VALUES (?, ?, ?, 'customer_id', 'Customer ID', 'string', true, '{}')
                """, PROPERTY_ID, PROJECT_ID, OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, 1, '{}', ?)
                """, ONTOLOGY_VERSION_ID, PROJECT_ID, ADMIN_ID);
        insertMapping(ACTIVE_MAPPING_ID, "ACTIVE");
        insertMapping(DRAFT_MAPPING_ID, "DRAFT");
        insertMapping(OTHER_ACTIVE_MAPPING_ID, "ACTIVE");
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void activeMappingAtomicallyCreatesFullSnapshotAndPendingFunnel() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        String body = mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.mappingId").value(ACTIVE_MAPPING_ID))
                .andExpect(jsonPath("$.data.datasetVersion.batchMode").value("FULL_SNAPSHOT"))
                .andExpect(jsonPath("$.data.datasetVersion.status").value("HYDRATING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andExpect(jsonPath("$.data.createdByDisplayName").value("平台管理员"))
                .andReturn().getResponse().getContentAsString();

        String versionId = JsonPath.read(body, "$.data.id");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dataset_version WHERE id = ?", Integer.class, versionId
        )).isEqualTo(1);
    }

    @Test
    void operationFieldInfersDeltaAndLatestPredecessor() throws Exception {
        String predecessorId = insertConsumedVersion(1, null);
        jdbcTemplate.update("UPDATE ontology_mapping SET operation_field_id = ? WHERE id = ?", OPERATION_FIELD_ID, ACTIVE_MAPPING_ID);
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion.batchMode").value("UPSERT_DELTA"))
                .andExpect(jsonPath("$.data.datasetVersion.predecessorVersionId").value(predecessorId));
    }

    @Test
    void firstDeltaHasNoPredecessor() throws Exception {
        jdbcTemplate.update("UPDATE ontology_mapping SET operation_field_id = ? WHERE id = ?", OPERATION_FIELD_ID, ACTIVE_MAPPING_ID);
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion.batchMode").value("UPSERT_DELTA"))
                .andExpect(jsonPath("$.data.datasetVersion.predecessorVersionId").doesNotExist());
    }

    @Test
    void preflightFailureRollsBackVersionAndFunnel() throws Exception {
        jdbcTemplate.update("UPDATE ontology_mapping_field SET transform_expression = 'trim(value)' WHERE mapping_id = ?", ACTIVE_MAPPING_ID);
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("FUNNEL_UNSUPPORTED_TRANSFORM"));

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dataset_version", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM funnel_run", Integer.class)).isZero();
    }

    @Test
    void rejectsDraftMappingSchemaDriftMissingLocatorAndExistingActiveSlot() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, DRAFT_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("FUNNEL_MAPPING_NOT_READY"));

        jdbcTemplate.update("UPDATE ontology_mapping SET schema_snapshot_id = RANDOM_UUID() WHERE id = ?", ACTIVE_MAPPING_ID);
        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_SCHEMA_MISMATCH"));
        jdbcTemplate.update("UPDATE ontology_mapping SET schema_snapshot_id = ? WHERE id = ?", SNAPSHOT_ID, ACTIVE_MAPPING_ID);

        jdbcTemplate.update("UPDATE data_dataset SET locator_json = '{}' FORMAT JSON WHERE id = ?", DATASET_ID);
        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("DATASET_LOCATOR_MISSING"));
        jdbcTemplate.update("UPDATE data_dataset SET locator_json = '{\"schema\":\"staging\",\"table\":\"customers\"}' FORMAT JSON WHERE id = ?", DATASET_ID);

        insertConsumedVersion(1, 1);
        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_ACTIVE"));
    }

    @Test
    void analystCannotCreateButCanReadHistory() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(adminToken))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE project_member
                SET role = 'ANALYST'
                WHERE project_id = ? AND user_id = (SELECT id FROM user_account WHERE username = 'analyst')
                """, PROJECT_ID);
        var analystToken = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(analystToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).cookie(analystToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].mappingId").value(ACTIVE_MAPPING_ID));
    }

    @Test
    void historyValidatesLimitAndUsesLatestAttemptForRequestedMapping() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        String first = mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, OTHER_ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String otherMappingVersionId = JsonPath.read(first, "$.data.id");
        jdbcTemplate.update("UPDATE funnel_run SET status = 'FAILED', finished_at = CURRENT_TIMESTAMP WHERE dataset_version_id = ?", otherMappingVersionId);
        jdbcTemplate.update("UPDATE dataset_version SET status = 'FAILED', active_slot = NULL WHERE id = ?", otherMappingVersionId);
        String second = mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).with(csrf()).cookie(token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String retainedVersionId = JsonPath.read(second, "$.data.id");
        jdbcTemplate.update(
                "UPDATE funnel_run SET status = 'FAILED', active_slot = NULL, finished_at = CURRENT_TIMESTAMP WHERE dataset_version_id = ?",
                retainedVersionId
        );
        jdbcTemplate.update("""
                INSERT INTO funnel_run (
                    id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                    status, active_slot, attempt_no, created_by
                )
                SELECT RANDOM_UUID(), project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                    'PENDING', 1, 2, created_by
                FROM funnel_run
                WHERE dataset_version_id = ? AND attempt_no = 1
                """, retainedVersionId);
        jdbcTemplate.update("""
                INSERT INTO funnel_run (
                    id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                    status, active_slot, attempt_no, created_by
                )
                SELECT RANDOM_UUID(), project_id, dataset_version_id, ?, object_type_id, ontology_version_id,
                    'FAILED', NULL, 99, created_by
                FROM funnel_run
                WHERE dataset_version_id = ? AND mapping_id = ?
                LIMIT 1
                """, OTHER_ACTIVE_MAPPING_ID, retainedVersionId, ACTIVE_MAPPING_ID);

        mockMvc.perform(get(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).param("limit", "0").cookie(token)).andExpect(status().isBadRequest());
        mockMvc.perform(get(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).param("limit", "101").cookie(token)).andExpect(status().isBadRequest());
        mockMvc.perform(get(DIRECT_RUNS_PATH, PROJECT_ID, ACTIVE_MAPPING_ID).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].latestFunnelRun.attemptNo").value(2));
    }

    @Test
    void retryKeepsLogicalIdIncrementsAttemptAndAuditsOldId() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String versionId = JsonPath.read(created, "$.data.id");
        String firstFunnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");
        failRun(versionId, firstFunnelRunId);

        String retried = mockMvc.perform(post(
                        DIRECT_RUNS_PATH + "/{datasetVersionId}/retry",
                        PROJECT_ID, ACTIVE_MAPPING_ID, versionId
                ).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(versionId))
                .andExpect(jsonPath("$.data.datasetVersion.status").value("HYDRATING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.attemptNo").value(2))
                .andReturn().getResponse().getContentAsString();

        String retriedFunnelRunId = JsonPath.read(retried, "$.data.latestFunnelRun.id");
        assertThat(retriedFunnelRunId).isNotEqualTo(firstFunnelRunId);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT resource_id
                FROM audit_event
                WHERE project_id = ? AND event_type = 'MAPPING_HYDRATION_RETRIED'
                """, String.class, PROJECT_ID)).isEqualTo(versionId);
        String payload = recoveryAuditPayload("MAPPING_HYDRATION_RETRIED");
        assertThat(payload)
                .contains(ACTIVE_MAPPING_ID)
                .contains(versionId)
                .contains(retriedFunnelRunId)
                .contains("\"attemptNo\":2")
                .doesNotContain("replacedDatasetVersionId");
    }

    @Test
    void restartAbortsOldVersionCreatesReplacementAndAuditsOldAndNewIds() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String oldVersionId = JsonPath.read(created, "$.data.id");
        String firstFunnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");
        failRun(oldVersionId, firstFunnelRunId);

        String restarted = mockMvc.perform(post(
                        DIRECT_RUNS_PATH + "/{datasetVersionId}/restart",
                        PROJECT_ID, ACTIVE_MAPPING_ID, oldVersionId
                ).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").isNotEmpty())
                .andExpect(jsonPath("$.data.datasetVersion.status").value("HYDRATING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.status").value("PENDING"))
                .andExpect(jsonPath("$.data.latestFunnelRun.attemptNo").value(1))
                .andReturn().getResponse().getContentAsString();

        String replacementVersionId = JsonPath.read(restarted, "$.data.id");
        String replacementFunnelRunId = JsonPath.read(restarted, "$.data.latestFunnelRun.id");
        assertThat(replacementVersionId).isNotEqualTo(oldVersionId);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, active_slot FROM dataset_version WHERE id = ?", oldVersionId
        )).containsEntry("STATUS", "ABORTED").containsEntry("ACTIVE_SLOT", null);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT resource_id
                FROM audit_event
                WHERE project_id = ? AND event_type = 'MAPPING_HYDRATION_RESTARTED'
                """, String.class, PROJECT_ID)).isEqualTo(replacementVersionId);
        String payload = recoveryAuditPayload("MAPPING_HYDRATION_RESTARTED");
        assertThat(payload)
                .contains(ACTIVE_MAPPING_ID)
                .contains(replacementVersionId)
                .contains(replacementFunnelRunId)
                .contains("\"attemptNo\":1")
                .contains("\"replacedDatasetVersionId\":\"" + oldVersionId + "\"");
    }

    @Test
    void recoveryRejectsActiveSucceededAndMissingVersions() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String versionId = JsonPath.read(created, "$.data.id");
        String funnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");

        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "retry", "DATASET_VERSION_INVALID_STATE");
        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "restart", "DATASET_VERSION_INVALID_STATE");

        jdbcTemplate.update("UPDATE funnel_run SET status = 'SUCCEEDED', active_slot = NULL, finished_at = CURRENT_TIMESTAMP WHERE id = ?", funnelRunId);
        jdbcTemplate.update("UPDATE dataset_version SET status = 'CONSUMED', active_slot = NULL, consumed_at = CURRENT_TIMESTAMP WHERE id = ?", versionId);
        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "retry", "DATASET_VERSION_INVALID_STATE");
        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "restart", "DATASET_VERSION_INVALID_STATE");

        mockMvc.perform(post(
                        DIRECT_RUNS_PATH + "/{datasetVersionId}/retry",
                        PROJECT_ID, ACTIVE_MAPPING_ID, "85000000-0000-0000-0000-000000000099"
                ).with(csrf()).cookie(token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_NOT_FOUND"));
    }

    @Test
    void recoveryRejectsLatestFailedVersionWithoutActiveSlot() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String versionId = JsonPath.read(created, "$.data.id");
        String funnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");
        failRun(versionId, funnelRunId);
        jdbcTemplate.update("UPDATE dataset_version SET active_slot = NULL WHERE id = ?", versionId);

        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "retry", "DATASET_VERSION_INVALID_STATE");
        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, versionId, "restart", "DATASET_VERSION_INVALID_STATE");

        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, active_slot FROM dataset_version WHERE id = ?", versionId
        )).containsEntry("STATUS", "COMMITTED").containsEntry("ACTIVE_SLOT", null);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM funnel_run WHERE dataset_version_id = ?", Integer.class, versionId
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE event_type IN ('MAPPING_HYDRATION_RETRIED', 'MAPPING_HYDRATION_RESTARTED')
                """, Integer.class)).isZero();
    }

    @Test
    void recoveryRejectsMismatchedMapping() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String versionId = JsonPath.read(created, "$.data.id");
        String funnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");
        failRun(versionId, funnelRunId);

        assertRecoveryRejected(token, OTHER_ACTIVE_MAPPING_ID, versionId, "retry", "DATASET_VERSION_INVALID_STATE");
        assertRecoveryRejected(token, OTHER_ACTIVE_MAPPING_ID, versionId, "restart", "DATASET_VERSION_INVALID_STATE");
    }

    @Test
    void recoveryRejectsOlderFailedVersion() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String older = createHydration(token, ACTIVE_MAPPING_ID);
        String olderVersionId = JsonPath.read(older, "$.data.id");
        failRun(olderVersionId, JsonPath.read(older, "$.data.latestFunnelRun.id"));
        jdbcTemplate.update("UPDATE dataset_version SET active_slot = NULL WHERE id = ?", olderVersionId);

        String latest = createHydration(token, ACTIVE_MAPPING_ID);
        failRun(JsonPath.read(latest, "$.data.id"), JsonPath.read(latest, "$.data.latestFunnelRun.id"));

        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, olderVersionId, "retry", "DATASET_VERSION_INVALID_STATE");
        assertRecoveryRejected(token, ACTIVE_MAPPING_ID, olderVersionId, "restart", "DATASET_VERSION_INVALID_STATE");
    }

    @Test
    void restartPreflightFailureRollsBackAbandon() throws Exception {
        Cookie token = TestAuth.session(mockMvc, "admin", "admin123");
        String created = createHydration(token, ACTIVE_MAPPING_ID);
        String versionId = JsonPath.read(created, "$.data.id");
        String funnelRunId = JsonPath.read(created, "$.data.latestFunnelRun.id");
        failRun(versionId, funnelRunId);
        jdbcTemplate.update("UPDATE ontology_mapping_field SET transform_expression = 'trim(value)' WHERE mapping_id = ?", ACTIVE_MAPPING_ID);

        mockMvc.perform(post(
                        DIRECT_RUNS_PATH + "/{datasetVersionId}/restart",
                        PROJECT_ID, ACTIVE_MAPPING_ID, versionId
                ).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("FUNNEL_UNSUPPORTED_TRANSFORM"));

        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, active_slot FROM dataset_version WHERE id = ?", versionId
        )).containsEntry("STATUS", "COMMITTED").containsEntry("ACTIVE_SLOT", 1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dataset_version", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM funnel_run", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'MAPPING_HYDRATION_RESTARTED'",
                Integer.class
        )).isZero();
    }

    private String createHydration(Cookie token, String mappingId) throws Exception {
        return mockMvc.perform(post(DIRECT_RUNS_PATH, PROJECT_ID, mappingId).with(csrf()).cookie(token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private void assertRecoveryRejected(
            Cookie token, String mappingId, String versionId, String action, String errorCode
    ) throws Exception {
        mockMvc.perform(post(
                        DIRECT_RUNS_PATH + "/{datasetVersionId}/" + action,
                        PROJECT_ID, mappingId, versionId
                ).with(csrf()).cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value(errorCode));
    }

    private String recoveryAuditPayload(String eventType) {
        String payload = jdbcTemplate.queryForObject("""
                SELECT payload_json
                FROM audit_event
                WHERE project_id = ? AND event_type = ?
                """, String.class, PROJECT_ID, eventType);
        Object decoded = JsonPath.read(payload, "$");
        return decoded instanceof String value ? value : payload;
    }

    private void failRun(String versionId, String funnelRunId) {
        jdbcTemplate.update("""
                UPDATE funnel_run
                SET status = 'FAILED', active_slot = NULL, error_code = 'TEST_FAILURE',
                    error_summary = 'retry me', finished_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, funnelRunId);
        jdbcTemplate.update("""
                UPDATE dataset_version
                SET status = 'COMMITTED', active_slot = 1, error_summary = 'retry me',
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, versionId);
    }

    private void insertField(String id, String code, int ordinal) {
        jdbcTemplate.update("""
                INSERT INTO data_field (id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal)
                VALUES (?, ?, ?, ?, ?, ?, 'STRING', false, ?)
                """, id, PROJECT_ID, DATASET_ID, SNAPSHOT_ID, code, code, ordinal);
    }

    private void insertMapping(String id, String status) {
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping (id, project_id, dataset_id, object_type_id, name, status, schema_snapshot_id, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, PROJECT_ID, DATASET_ID, OBJECT_TYPE_ID, "Mapping " + id.substring(id.length() - 1), status, SNAPSHOT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_field (id, project_id, mapping_id, source_field_id, target_property_id, field_role)
                VALUES (RANDOM_UUID(), ?, ?, ?, ?, 'PRIMARY_KEY')
                """, PROJECT_ID, id, FIELD_ID, PROPERTY_ID);
    }

    private String insertConsumedVersion(long versionNo, Integer activeSlot) {
        String id = "85000000-0000-0000-0000-0000000000" + (20 + versionNo);
        jdbcTemplate.update("""
                INSERT INTO dataset_version (id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot, data_locator_json, created_by, consumed_at)
                VALUES (?, ?, ?, ?, ?, 'CONSUMED', ?, '{"schema":"staging","table":"customers"}' FORMAT JSON, ?, CURRENT_TIMESTAMP)
                """, id, PROJECT_ID, DATASET_ID, versionNo, SNAPSHOT_ID, activeSlot, ADMIN_ID);
        return id;
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_record");
        jdbcTemplate.update("DELETE FROM funnel_run_object_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run");
        jdbcTemplate.update("DELETE FROM dataset_version");
        jdbcTemplate.update(
                "DELETE FROM ontology_mapping_field WHERE mapping_id IN (?, ?, ?)",
                ACTIVE_MAPPING_ID, DRAFT_MAPPING_ID, OTHER_ACTIVE_MAPPING_ID
        );
        jdbcTemplate.update(
                "DELETE FROM ontology_mapping WHERE id IN (?, ?, ?)",
                ACTIVE_MAPPING_ID, DRAFT_MAPPING_ID, OTHER_ACTIVE_MAPPING_ID
        );
        jdbcTemplate.update("DELETE FROM data_field WHERE dataset_id = ?", DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE id = ?", DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", SNAPSHOT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", SOURCE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE id = ?", PROPERTY_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ONTOLOGY_VERSION_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND resource_type IN ('FUNNEL_RUN', 'DATASET_VERSION')", PROJECT_ID);
        jdbcTemplate.update("""
                UPDATE project_member
                SET role = 'VIEWER'
                WHERE project_id = ? AND user_id = (SELECT id FROM user_account WHERE username = 'analyst')
                """, PROJECT_ID);
    }
}
