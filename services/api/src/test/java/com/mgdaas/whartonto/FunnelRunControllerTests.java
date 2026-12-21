package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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
class FunnelRunControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String SOURCE_ID = "84000000-0000-0000-0000-000000000001";
    private static final String SNAPSHOT_ID = "84000000-0000-0000-0000-000000000002";
    private static final String DATASET_ID = "84000000-0000-0000-0000-000000000003";
    private static final String FIELD_ID = "84000000-0000-0000-0000-000000000004";
    private static final String OBJECT_TYPE_ID = "84000000-0000-0000-0000-000000000005";
    private static final String PROPERTY_ID = "84000000-0000-0000-0000-000000000006";
    private static final String ONTOLOGY_VERSION_ID = "84000000-0000-0000-0000-000000000007";
    private static final String ACTIVE_MAPPING_ID = "84000000-0000-0000-0000-000000000008";
    private static final String DRAFT_MAPPING_ID = "84000000-0000-0000-0000-000000000009";
    private static final String DATASET_VERSION_ID = "84000000-0000-0000-0000-000000000010";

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
                VALUES (?, ?, 'Funnel staging', 'funnel_staging', 'POSTGRES', '{}', '{}', 'ACTIVE', ?)
                """, SOURCE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', ?)
                """, SNAPSHOT_ID, PROJECT_ID, SOURCE_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (
                    id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                    external_name, sync_mode, locator_json
                ) VALUES (?, ?, ?, ?, 'customers', 'Customers', 'TABLE', 'staging.customers', 'FULL_REFRESH',
                    '{"schema":"staging","table":"customers"}' FORMAT JSON)
                """, DATASET_ID, PROJECT_ID, SOURCE_ID, SNAPSHOT_ID);
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal
                ) VALUES (?, ?, ?, ?, 'customer_id', 'Customer ID', 'STRING', false, 1)
                """, FIELD_ID, PROJECT_ID, DATASET_ID, SNAPSHOT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (
                    id, project_id, code, name, primary_key_property, status, created_by
                ) VALUES (?, ?, 'customer', 'Customer', 'customer_id', 'ACTIVE', ?)
                """, OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (
                    id, project_id, object_type_id, code, name, data_type, required, rule_json
                ) VALUES (?, ?, ?, 'customer_id', 'Customer ID', 'string', true, '{}')
                """, PROPERTY_ID, PROJECT_ID, OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, 1, '{}', ?)
                """, ONTOLOGY_VERSION_ID, PROJECT_ID, ADMIN_ID);
        insertMapping(ACTIVE_MAPPING_ID, "ACTIVE", null);
        insertMapping(DRAFT_MAPPING_ID, "DRAFT", null);
        jdbcTemplate.update("""
                INSERT INTO dataset_version (
                    id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                    data_locator_json, created_by
                ) VALUES (?, ?, ?, 1, ?, 'COMMITTED', 1,
                    '{"schema":"staging","table":"customers"}' FORMAT JSON, ?)
                """, DATASET_VERSION_ID, PROJECT_ID, DATASET_ID, SNAPSHOT_ID, ADMIN_ID);
    }

    @AfterEach
    void restorePasswords() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void activatingSecondMappingForObjectTypeIsAllowedForMultisourceHydration() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", PROJECT_ID, DRAFT_MAPPING_ID)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ontology_mapping WHERE id = ?",
                String.class,
                DRAFT_MAPPING_ID
        )).isEqualTo("ACTIVE");
    }

    @Test
    void validCommittedVersionCreatesOnePinnedPendingRun() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        String first = createRun(token, ACTIVE_MAPPING_ID)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.deletedCount").value(0))
                .andExpect(jsonPath("$.data.attemptNo").value(1))
                .andExpect(jsonPath("$.data.ontologyVersionId").value(ONTOLOGY_VERSION_ID))
                .andReturn().getResponse().getContentAsString();
        String runId = JsonPath.read(first, "$.data.id");

        createRun(token, ACTIVE_MAPPING_ID)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(runId));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM dataset_version WHERE id = ?",
                String.class,
                DATASET_VERSION_ID
        )).isEqualTo("HYDRATING");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM funnel_run", Integer.class)).isEqualTo(1);

        mockMvc.perform(get("/api/v1/projects/{projectId}/funnel-runs/{runId}", PROJECT_ID, runId)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mappingId").value(ACTIVE_MAPPING_ID));

        mockMvc.perform(get("/api/v1/projects/{projectId}/funnel-runs", PROJECT_ID)
                        .param("datasetVersionId", DATASET_VERSION_ID)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(runId));
    }

    @Test
    void preflightRejectsDraftMappingAndUnsupportedTransform() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        createRun(token, DRAFT_MAPPING_ID)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("FUNNEL_MAPPING_NOT_READY"));

        jdbcTemplate.update(
                "UPDATE ontology_mapping_field SET transform_expression = 'trim(value)' WHERE mapping_id = ?",
                ACTIVE_MAPPING_ID
        );
        createRun(token, ACTIVE_MAPPING_ID)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("FUNNEL_UNSUPPORTED_TRANSFORM"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM dataset_version WHERE id = ?",
                String.class,
                DATASET_VERSION_ID
        )).isEqualTo("COMMITTED");
    }

    @Test
    void viewerCannotCreateOrInspectFunnelRuns() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        createRun(token, ACTIVE_MAPPING_ID)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get("/api/v1/projects/{projectId}/funnel-runs/{runId}", PROJECT_ID, "99999999-0000-0000-0000-000000000999")
                        .cookie(token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    private org.springframework.test.web.servlet.ResultActions createRun(
            jakarta.servlet.http.Cookie token,
            String mappingId
    ) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/funnel-runs", PROJECT_ID)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"datasetVersionId\":\"%s\",\"mappingId\":\"%s\"}".formatted(
                        DATASET_VERSION_ID,
                        mappingId
                )));
    }

    private void insertMapping(String mappingId, String status, String transform) {
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping (
                    id, project_id, dataset_id, object_type_id, name, status, schema_snapshot_id, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                mappingId,
                PROJECT_ID,
                DATASET_ID,
                OBJECT_TYPE_ID,
                "Mapping " + mappingId.substring(mappingId.length() - 1),
                status,
                SNAPSHOT_ID,
                ADMIN_ID
        );
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_field (
                    id, project_id, mapping_id, source_field_id, target_property_id, field_role,
                    transform_expression
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, 'PRIMARY_KEY', ?)
                """, PROJECT_ID, mappingId, FIELD_ID, PROPERTY_ID, transform);
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_record");
        jdbcTemplate.update("DELETE FROM funnel_run_object_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run");
        jdbcTemplate.update("DELETE FROM dataset_version");
        jdbcTemplate.update("DELETE FROM ontology_mapping_field WHERE mapping_id IN (?, ?)", ACTIVE_MAPPING_ID, DRAFT_MAPPING_ID);
        jdbcTemplate.update("DELETE FROM ontology_mapping WHERE id IN (?, ?)", ACTIVE_MAPPING_ID, DRAFT_MAPPING_ID);
        jdbcTemplate.update("DELETE FROM data_field WHERE id = ?", FIELD_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE id = ?", DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", SNAPSHOT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", SOURCE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE id = ?", PROPERTY_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ONTOLOGY_VERSION_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND resource_type = 'FUNNEL_RUN'", PROJECT_ID);
    }
}
