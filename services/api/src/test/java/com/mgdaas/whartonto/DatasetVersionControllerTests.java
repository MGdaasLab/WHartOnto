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
class DatasetVersionControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String ANALYST_ID = "00000000-0000-0000-0000-000000000002";
    private static final String SOURCE_ID = "81000000-0000-0000-0000-000000000001";
    private static final String SNAPSHOT_ID = "82000000-0000-0000-0000-000000000001";
    private static final String DATASET_ID = "83000000-0000-0000-0000-000000000001";
    private static final String EMPTY_LOCATOR_DATASET_ID = "83000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_record");
        jdbcTemplate.update("DELETE FROM funnel_run_object_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run");
        jdbcTemplate.update("DELETE FROM dataset_version");
        jdbcTemplate.update("DELETE FROM data_field WHERE dataset_id IN (?, ?)", DATASET_ID, EMPTY_LOCATOR_DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE id IN (?, ?)", DATASET_ID, EMPTY_LOCATOR_DATASET_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", SNAPSHOT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", SOURCE_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND resource_type = 'DATASET_VERSION'", PROJECT_ID);

        jdbcTemplate.update("""
                INSERT INTO data_source (
                    id, project_id, name, code, type, config_json, external_ref_json, status, created_by
                ) VALUES (?, ?, 'M3 staging', 'm3_staging', 'POSTGRES', '{}', '{}', 'ACTIVE', ?)
                """, SOURCE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', ?)
                """, SNAPSHOT_ID, PROJECT_ID, SOURCE_ID, ADMIN_ID);
        insertDataset(DATASET_ID, "{\"schema\":\"staging\",\"table\":\"customer_unified\"}");
        insertDataset(EMPTY_LOCATOR_DATASET_ID, "{}");
    }

    @AfterEach
    void restorePasswords() {
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void adminCreatesCommitsAndListsDatasetVersion() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"schemaSnapshotId\":\"%s\"}".formatted(SNAPSHOT_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WRITING"))
                .andExpect(jsonPath("$.data.versionNo").value(1))
                .andExpect(jsonPath("$.data.datasetId").value(DATASET_ID))
                .andReturn().getResponse().getContentAsString();
        String versionId = JsonPath.read(created, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/dataset-versions/{versionId}/commit", PROJECT_ID, versionId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportedRowCount\":2,\"checksum\":\"sha256:abc\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMMITTED"))
                .andExpect(jsonPath("$.data.reportedRowCount").value(2))
                .andExpect(jsonPath("$.data.checksum").value("sha256:abc"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(versionId));

        mockMvc.perform(get("/api/v1/projects/{projectId}/dataset-versions/{versionId}", PROJECT_ID, versionId)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMMITTED"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE project_id = ? AND resource_id = ? AND event_type IN ('DATASET_VERSION_BEGUN', 'DATASET_VERSION_COMMITTED')",
                Integer.class,
                PROJECT_ID,
                versionId
        )).isEqualTo(2);
    }

    @Test
    void deltaVersionPersistsBatchContractAndCommitWatermark() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "schemaSnapshotId":"%s",
                                  "batchMode":"UPSERT_DELTA"
                                }
                                """.formatted(SNAPSHOT_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.batchMode").value("UPSERT_DELTA"))
                .andReturn().getResponse().getContentAsString();
        String versionId = JsonPath.read(created, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/dataset-versions/{versionId}/commit", PROJECT_ID, versionId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reportedRowCount":1,
                                  "checksum":"sha256:delta",
                                  "watermark":{"lsn":"0/16B6C50"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.batchMode").value("UPSERT_DELTA"))
                .andExpect(jsonPath("$.data.watermark.lsn").value("0/16B6C50"));
    }

    @Test
    void deltaVersionRequiresTheLatestConsumablePredecessor() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        String firstVersion = createVersion(token);
        commitVersion(token, firstVersion).andExpect(status().isOk());
        markConsumed(firstVersion);

        createDeltaVersionRequest(token, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_PREDECESSOR_INVALID"));

        String secondVersion = createDeltaVersionRequest(token, firstVersion)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        secondVersion = JsonPath.read(secondVersion, "$.data.id");
        commitVersion(token, secondVersion).andExpect(status().isOk());
        markConsumed(secondVersion);

        createDeltaVersionRequest(token, firstVersion)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_PREDECESSOR_INVALID"));
    }

    @Test
    void activeVersionBlocksAnotherCreateUntilCommittedVersionIsAborted() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        String versionId = createVersion(token);

        createVersionRequest(token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_ACTIVE"));

        commitVersion(token, versionId).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/dataset-versions/{versionId}/abort", PROJECT_ID, versionId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ABORTED"));

        createVersionRequest(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionNo").value(2));
    }

    @Test
    void invalidTransitionAndMissingLocatorReturnStableErrors() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        String versionId = createVersion(token);

        mockMvc.perform(post("/api/v1/projects/{projectId}/dataset-versions/{versionId}/abort", PROJECT_ID, versionId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk());
        commitVersion(token, versionId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATASET_VERSION_INVALID_STATE"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, EMPTY_LOCATOR_DATASET_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"schemaSnapshotId\":\"%s\"}".formatted(SNAPSHOT_ID)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATASET_LOCATOR_MISSING"));
    }

    @Test
    void viewerCannotMutateOrReadDatasetVersions() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        createVersionRequest(token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                        .cookie(token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    private void insertDataset(String id, String locatorJson) {
        jdbcTemplate.update("""
                INSERT INTO data_dataset (
                    id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                    external_name, sync_mode, locator_json
                ) VALUES (?, ?, ?, ?, ?, ?, 'TABLE', ?, 'FULL_REFRESH', ? FORMAT JSON)
                """,
                id,
                PROJECT_ID,
                SOURCE_ID,
                SNAPSHOT_ID,
                "dataset_" + id.substring(id.length() - 1),
                "Dataset " + id.substring(id.length() - 1),
                "staging.table_" + id.substring(id.length() - 1),
                locatorJson
        );
    }

    private String createVersion(jakarta.servlet.http.Cookie token) throws Exception {
        String response = createVersionRequest(token)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private org.springframework.test.web.servlet.ResultActions createVersionRequest(jakarta.servlet.http.Cookie token) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"schemaSnapshotId\":\"%s\"}".formatted(SNAPSHOT_ID)));
    }

    private org.springframework.test.web.servlet.ResultActions createDeltaVersionRequest(
            jakarta.servlet.http.Cookie token,
            String predecessorVersionId
    ) throws Exception {
        String predecessor = predecessorVersionId == null
                ? "null"
                : "\"" + predecessorVersionId + "\"";
        return mockMvc.perform(post("/api/v1/projects/{projectId}/datasets/{datasetId}/versions", PROJECT_ID, DATASET_ID)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"schemaSnapshotId":"%s","batchMode":"UPSERT_DELTA","predecessorVersionId":%s}
                        """.formatted(SNAPSHOT_ID, predecessor)));
    }

    private org.springframework.test.web.servlet.ResultActions commitVersion(jakarta.servlet.http.Cookie token, String versionId) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/dataset-versions/{versionId}/commit", PROJECT_ID, versionId)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"));
    }

    private void markConsumed(String versionId) {
        jdbcTemplate.update(
                "UPDATE dataset_version SET status = 'CONSUMED', active_slot = NULL, consumed_at = CURRENT_TIMESTAMP WHERE id = ?",
                versionId
        );
    }
}
