package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import com.mgdaas.whartonto.integration.adapter.DataSourceConfig;
import com.mgdaas.whartonto.integration.adapter.DiscoveredDataset;
import com.mgdaas.whartonto.integration.adapter.DiscoveredField;
import com.mgdaas.whartonto.integration.adapter.DiscoveredSchema;
import com.mgdaas.whartonto.integration.adapter.IntegrationAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DatasetControllerTests {
    private static final String DRP_PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String ANALYST_ID = "00000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean(name = "mockIntegrationAdapter")
    private IntegrationAdapter integrationAdapter;

    @BeforeEach
    void setUp() {
        when(integrationAdapter.priority()).thenReturn(1000);
        when(integrationAdapter.supports(any(DataSourceConfig.class))).thenReturn(true);
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchema());
        jdbcTemplate.update("UPDATE user_account SET password_hash = ? WHERE id = ?", "{noop}admin123", ADMIN_ID);
        jdbcTemplate.update("UPDATE user_account SET password_hash = ? WHERE id = ?", "{noop}viewer123", ANALYST_ID);
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        jdbcTemplate.update("DELETE FROM data_field WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND event_type IN ('DATA_SOURCE_CREATED', 'DATA_SCHEMA_DISCOVERED')", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE project_id = ?", DRP_PROJECT_ID);
    }

    @AfterEach
    void restorePasswords() {
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void adminDiscoversSchemaAndListsDatasetsAndFields() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);

        String discoveryResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshotId").exists())
                .andExpect(jsonPath("$.data.datasets[*].code", hasItem("org_unit")))
                .andExpect(jsonPath("$.data.datasets[*].code", hasItem("contract")))
                .andExpect(jsonPath("$.data.datasets[*].configJson").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertNoSensitiveLeak(discoveryResponse);

        String datasetsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("org_unit")))
                .andExpect(jsonPath("$.data[*].code", hasItem("contract")))
                .andExpect(jsonPath("$.data[*].configJson").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertNoSensitiveLeak(datasetsResponse);

        String orgUnitDatasetId = datasetIdByCode(datasetsResponse, "org_unit");
        String fieldsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", DRP_PROJECT_ID, orgUnitDatasetId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("id")))
                .andExpect(jsonPath("$.data[*].code", hasItem("parent_id")))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertNoSensitiveLeak(fieldsResponse);

        Integer auditCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE project_id = ?
                  AND resource_id = ?
                  AND event_type = 'DATA_SCHEMA_DISCOVERED'
                  AND CAST(payload_json AS VARCHAR) LIKE '%datasetCount%'
                """, Integer.class, DRP_PROJECT_ID, sourceId);
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    void viewerCanListDatasetsAndFieldsButCannotDiscoverSchema() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());
        var viewerToken = TestAuth.session(mockMvc, "analyst", "viewer123");

        String datasetsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("org_unit")))
                .andReturn()
                .getResponse()
                .getContentAsString();

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", DRP_PROJECT_ID, datasetIdByCode(datasetsResponse, "org_unit"))
                        .with(csrf())
                        .cookie(viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("id")));

        discoverSchema(viewerToken, sourceId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void unknownSourceDiscoverReturnsNotFound() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                        DRP_PROJECT_ID,
                        "99999999-0000-0000-0000-000000000999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATA_SOURCE_NOT_FOUND"));
    }

    @Test
    void unknownDatasetFieldsReturnsControlledNotFound() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        "99999999-0000-0000-0000-000000000999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATASET_NOT_FOUND"))
                .andExpect(content().string(not(containsString("data_field"))));
    }

    @Test
    void schemaDiscoveryFailureIsSanitized() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class)))
                .thenThrow(new IllegalStateException("password=top-secret host=10.0.0.1"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("SCHEMA_DISCOVERY_FAILED"))
                .andExpect(content().string(not(containsString("top-secret"))))
                .andExpect(content().string(not(containsString("10.0.0.1"))));
    }

    @Test
    void repeatedDiscoveryUpdatesCurrentDatasetWithoutDeletingOmittedDataset() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());
        String firstDatasetsResponse = listDatasets(adminToken);
        String orgUnitDatasetId = datasetIdByCode(firstDatasetsResponse, "org_unit");
        String contractDatasetId = datasetIdByCode(firstDatasetsResponse, "contract");

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(new DiscoveredSchema(
                List.of(new DiscoveredDataset(
                        "org_unit",
                        "Organization Unit Updated",
                        "TABLE",
                        "drp.org_unit",
                        List.of(new DiscoveredField("id", "Identifier", "STRING", false, 1, "uuid"))
                )),
                "{\"rawSchemaJson\":\"schema-secret-updated\"}"
        ));

        discoverSchema(adminToken, sourceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasets[0].code").value("org_unit"))
                .andExpect(jsonPath("$.data.datasets[0].name").value("Organization Unit Updated"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", DRP_PROJECT_ID, orgUnitDatasetId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].code").value("id"))
                .andExpect(jsonPath("$.data[0].name").value("Identifier"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("org_unit")))
                .andExpect(jsonPath("$.data[*].code", hasItem("contract")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", DRP_PROJECT_ID, contractDatasetId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)));

        Integer datasetCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM data_dataset
                WHERE project_id = ?
                  AND data_source_id = ?
                  AND code = 'org_unit'
                """, Integer.class, DRP_PROJECT_ID, sourceId);
        assertThat(datasetCount).isEqualTo(1);

        Integer staleDatasetCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM data_dataset
                WHERE project_id = ?
                  AND data_source_id = ?
                  AND code = 'contract'
                """, Integer.class, DRP_PROJECT_ID, sourceId);
        assertThat(staleDatasetCount).isEqualTo(1);
    }

    @Test
    void emptyDiscoveryPreservesPreviouslyDiscoveredDatasets() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class)))
                .thenReturn(new DiscoveredSchema(List.of(), "{\"datasets\":[]}"));

        discoverSchema(adminToken, sourceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasets", hasSize(0)));

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[*].code", hasItem("org_unit")))
                .andExpect(jsonPath("$.data[*].code", hasItem("contract")));

        Integer datasetCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM data_dataset
                WHERE project_id = ?
                  AND data_source_id = ?
                """, Integer.class, DRP_PROJECT_ID, sourceId);
        assertThat(datasetCount).isEqualTo(2);
    }

    @Test
    void unchangedRediscoveryKeepsSnapshotVersionAndFieldRows() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());
        Integer snapshotsBefore = countSnapshots(sourceId);
        String datasetsBefore = listDatasets(adminToken);
        String orgUnitSnapshotBefore = datasetSnapshotIdByCode(datasetsBefore, "org_unit");
        String contractSnapshotBefore = datasetSnapshotIdByCode(datasetsBefore, "contract");
        Integer fieldsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_field WHERE project_id = ?",
                Integer.class, DRP_PROJECT_ID);

        // 相同内容重复 discover: 不发新快照版本, 数据集不换快照, 字段行不重铸
        discoverSchema(adminToken, sourceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshotId").value(nullValue()))
                .andExpect(jsonPath("$.data.strandedMappings").isEmpty());

        assertThat(countSnapshots(sourceId)).isEqualTo(snapshotsBefore);
        String datasetsAfter = listDatasets(adminToken);
        assertThat(datasetSnapshotIdByCode(datasetsAfter, "org_unit")).isEqualTo(orgUnitSnapshotBefore);
        assertThat(datasetSnapshotIdByCode(datasetsAfter, "contract")).isEqualTo(contractSnapshotBefore);
        Integer fieldsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_field WHERE project_id = ?",
                Integer.class, DRP_PROJECT_ID);
        assertThat(fieldsAfter).isEqualTo(fieldsBefore);

        // H2 JSON 列渲染格式与 PG 不同, 宽松断言: 第二条 payload 含 unchanged 标记
        java.util.List<String> payloads = jdbcTemplate.queryForList("""
                SELECT CAST(payload_json AS VARCHAR) FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'DATA_SCHEMA_DISCOVERED'
                ORDER BY created_at ASC
                """, String.class, DRP_PROJECT_ID, sourceId);
        assertThat(payloads).hasSize(2);
        assertThat(payloads.get(1)).contains("unchanged");
    }

    @Test
    void displayOnlyRediscoveryDoesNotCreateNewSchemaVersion() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());
        Integer snapshotsBefore = countSnapshots(sourceId);

        // 仅改数据集/字段展示名与列序: 结构指纹不变, 不得发新版本, 但数据集展示名要更新
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(new DiscoveredSchema(
                List.of(
                        new DiscoveredDataset(
                                "org_unit", "组织单元-改名", "TABLE", "drp.org_unit",
                                List.of(
                                        new DiscoveredField("id", "ID 改名", "STRING", false, 2, "uuid"),
                                        new DiscoveredField("name", "Name", "STRING", false, 1, "varchar"),
                                        new DiscoveredField("parent_id", "Parent ID", "STRING", true, 3, "uuid")
                                )
                        ),
                        new DiscoveredDataset(
                                "contract", "Contract", "TABLE", "drp.contract",
                                List.of(
                                        new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                        new DiscoveredField("contract_no", "Contract No", "STRING", false, 2, "varchar"),
                                        new DiscoveredField("amount", "Amount", "DECIMAL", true, 3, "numeric")
                                )
                        )
                ),
                "{\"rawSchemaJson\":\"display-only\"}"
        ));

        discoverSchema(adminToken, sourceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshotId").value(nullValue()));

        assertThat(countSnapshots(sourceId)).isEqualTo(snapshotsBefore);
        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'org_unit')].name").value(hasItem("组织单元-改名")));
    }

    @Test
    void rediscoveryWithSingleDatasetChangeOnlyAdvancesThatDataset() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        discoverSchema(adminToken, sourceId).andExpect(status().isOk());
        Integer snapshotsBefore = countSnapshots(sourceId);
        String datasetsBefore = listDatasets(adminToken);
        String orgUnitSnapshotBefore = datasetSnapshotIdByCode(datasetsBefore, "org_unit");
        String orgUnitDatasetId = datasetIdByCode(datasetsBefore, "org_unit");

        // org_unit 结构不变; contract 新增 remark 列: 只有 contract 前进快照
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(new DiscoveredSchema(
                List.of(
                        new DiscoveredDataset(
                                "org_unit", "Organization Unit", "TABLE", "drp.org_unit",
                                List.of(
                                        new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                        new DiscoveredField("name", "Name", "STRING", false, 2, "varchar"),
                                        new DiscoveredField("parent_id", "Parent ID", "STRING", true, 3, "uuid")
                                )
                        ),
                        new DiscoveredDataset(
                                "contract", "Contract", "TABLE", "drp.contract",
                                List.of(
                                        new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                        new DiscoveredField("contract_no", "Contract No", "STRING", false, 2, "varchar"),
                                        new DiscoveredField("amount", "Amount", "DECIMAL", true, 3, "numeric"),
                                        new DiscoveredField("remark", "Remark", "STRING", true, 4, "varchar")
                                )
                        )
                ),
                "{\"rawSchemaJson\":\"contract-v2\"}"
        ));

        String secondDiscovery = discoverSchema(adminToken, sourceId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshotId").value(notNullValue()))
                .andExpect(jsonPath("$.data.strandedMappings").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String newSnapshotId = JsonPath.read(secondDiscovery, "$.data.snapshotId");

        assertThat(countSnapshots(sourceId)).isEqualTo(snapshotsBefore + 1);
        String datasetsAfter = listDatasets(adminToken);
        assertThat(datasetSnapshotIdByCode(datasetsAfter, "org_unit")).isEqualTo(orgUnitSnapshotBefore);
        assertThat(datasetSnapshotIdByCode(datasetsAfter, "contract")).isEqualTo(newSnapshotId);

        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", DRP_PROJECT_ID, orgUnitDatasetId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)));

        // H2 JSON 列渲染格式与 PG 不同, 宽松断言: 第二条 payload 记录 changedDatasetCount=1
        java.util.List<String> payloads = jdbcTemplate.queryForList("""
                SELECT CAST(payload_json AS VARCHAR) FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'DATA_SCHEMA_DISCOVERED'
                ORDER BY created_at ASC
                """, String.class, DRP_PROJECT_ID, sourceId);
        assertThat(payloads).hasSize(2);
        assertThat(payloads.get(1)).contains("changedDatasetCount");
    }

    @Test
    void invalidDiscoveredSchemaReturnsControlledError() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDrpDataSource(adminToken);
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(new DiscoveredSchema(
                List.of(new DiscoveredDataset(
                        "contract",
                        "Contract",
                        "TABLE",
                        "drp.contract",
                        List.of(
                                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                new DiscoveredField("id", "Identifier", "STRING", false, 2, "uuid")
                        )
                )),
                "{\"password\":\"schema-secret\"}"
        ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("SCHEMA_DISCOVERY_FAILED"))
                .andExpect(content().string(not(containsString("schema-secret"))))
                .andExpect(content().string(not(containsString("uk_data_field"))));
    }

    private org.springframework.test.web.servlet.ResultActions discoverSchema(jakarta.servlet.http.Cookie token, String sourceId) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema", DRP_PROJECT_ID, sourceId)
                .with(csrf())
                .cookie(token));
    }

    private String listDatasets(jakarta.servlet.http.Cookie token) throws Exception {
        return mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String createDrpDataSource(jakarta.servlet.http.Cookie token) throws Exception {
        String body = """
                {
                  "name": "DRP ERP",
                  "code": "drp_erp",
                  "type": "POSTGRES",
                  "engine": "AIRBYTE",
                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp\\",\\"password\\":\\"top-secret\\"}"
                }
                """;

        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configJson").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String datasetIdByCode(String response, String code) {
        List<String> ids = JsonPath.read(response, "$.data[?(@.code == '" + code + "')].id");
        assertThat(ids).hasSize(1);
        return ids.get(0);
    }

    private Integer countSnapshots(String sourceId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_schema_snapshot WHERE data_source_id = ?",
                Integer.class,
                UUID.fromString(sourceId));
    }

    private String datasetSnapshotIdByCode(String response, String code) {
        List<String> values = JsonPath.read(response, "$.data[?(@.code == '" + code + "')].schemaSnapshotId");
        assertThat(values).hasSize(1);
        return values.get(0);
    }

    private DiscoveredSchema discoveredSchema() {
        return new DiscoveredSchema(
                List.of(
                        new DiscoveredDataset(
                                "org_unit",
                                "Organization Unit",
                                "TABLE",
                                "drp.org_unit",
                                List.of(
                                        new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                        new DiscoveredField("name", "Name", "STRING", false, 2, "varchar"),
                                        new DiscoveredField("parent_id", "Parent ID", "STRING", true, 3, "uuid")
                                )
                        ),
                        new DiscoveredDataset(
                                "contract",
                                "Contract",
                                "TABLE",
                                "drp.contract",
                                List.of(
                                        new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                        new DiscoveredField("contract_no", "Contract No", "STRING", false, 2, "varchar"),
                                        new DiscoveredField("amount", "Amount", "DECIMAL", true, 3, "numeric")
                                )
                        )
                ),
                "{\"rawSchemaJson\":\"schema-secret\",\"externalRefJson\":\"external-secret\"}"
        );
    }

    private void assertNoSensitiveLeak(String response) {
        assertThat(response)
                .doesNotContain("configJson")
                .doesNotContain("externalRefJson")
                .doesNotContain("rawSchemaJson")
                .doesNotContain("top-secret")
                .doesNotContain("schema-secret")
                .doesNotContain("external-secret");
    }
}
