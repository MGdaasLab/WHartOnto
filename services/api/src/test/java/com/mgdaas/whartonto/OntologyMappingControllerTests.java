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
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyMappingControllerTests {
    private static final String DRP_PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String OTHER_PROJECT_ID = "10000000-0000-0000-0000-000000000001";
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
        cleanIntegrationTables(DRP_PROJECT_ID);
        cleanOntologyTestObjects(DRP_PROJECT_ID);
        cleanIntegrationTables(OTHER_PROJECT_ID);
        cleanOntologyTestObjects(OTHER_PROJECT_ID);
    }

    @AfterEach
    void restorePasswords() {
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void createsValidatesActivatesListsAndArchivesMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);

        String createBody = """
                {
                  "name": "合同映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PROPERTY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idFieldId(),
                fixture.idPropertyId(),
                fixture.amountFieldId(),
                fixture.amountPropertyId()
        );

        String createResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("合同映射"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.fields.length()").value(2))
                .andExpect(content().string(not(containsString("configJson"))))
                .andExpect(content().string(not(containsString("rawSchemaJson"))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String mappingId = JsonPath.read(createResponse, "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem(mappingId)))
                .andExpect(jsonPath("$.data[*].status", hasItem("DRAFT")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fields[*].fieldRole", hasItem("PRIMARY_KEY")));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true))
                .andExpect(jsonPath("$.data.errors.length()").value(0));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        Integer auditCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE project_id = ?
                  AND resource_id = ?
                  AND event_type = 'ONTOLOGY_MAPPING_ACTIVATED'
                """, Integer.class, DRP_PROJECT_ID, mappingId);
        assertThat(auditCount).isEqualTo(1);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/archive", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"));
    }

    @Test
    void activatesMappingOnCurrentSnapshotAndRejectsStrandedSnapshot() throws Exception {
        // WHONTO-94 复现: 建草稿 -> 重复 discover 推进快照 -> 旧快照草稿激活必须被拒,
        // 基于新快照重建的草稿可以激活成功。
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);

        // 第二轮 discover 内容必须真实变化(新增 dept_code 列), 否则指纹短路不再推进快照
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));

        // 第二轮 discover: 数据集快照前进,旧字段 ID 仍在旧快照下可解析(结构完整)
        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                        DRP_PROJECT_ID, fixture.sourceId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        // 旧快照草稿: 映射校验本身通过(字段属于映射声明的旧快照),但激活必须被守卫拦截
        activateMapping(adminToken, DRP_PROJECT_ID, mappingId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_SCHEMA_OUTDATED"))
                .andExpect(jsonPath("$.message").value(containsString("rebuild")));

        // 状态未被改变
        Integer stillDraft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping WHERE id = ? AND status = 'DRAFT'",
                Integer.class, UUID.fromString(mappingId));
        assertThat(stillDraft).isEqualTo(1);

        // 按新快照重建后激活成功: 新快照 ID 从数据集当前指向读回
        String datasetsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> snapshotValues = JsonPath.read(datasetsResponse,
                "$.data[?(@.id == '" + fixture.datasetId() + "')].schemaSnapshotId");
        String currentSnapshotId = snapshotValues.get(0);
        String fieldsResponse = mockMvc.perform(
                        get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields?schemaSnapshotId={snapshot}",
                                DRP_PROJECT_ID, fixture.datasetId(), currentSnapshotId)
                                .with(csrf())
                                .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String newIdFieldId = idByCode(fieldsResponse, "id");
        String newAmountFieldId = idByCode(fieldsResponse, "amount");

        String rebuiltBody = """
                {
                  "name": "合同映射-重建",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PROPERTY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(), fixture.objectTypeId(), currentSnapshotId,
                newIdFieldId, fixture.idPropertyId(),
                newAmountFieldId, fixture.amountPropertyId());
        String rebuiltResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rebuiltBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String rebuiltId = JsonPath.read(rebuiltResponse, "$.data.id");

        activateMapping(adminToken, DRP_PROJECT_ID, rebuiltId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void schemaDiscoveryReportsStrandedMappings() throws Exception {
        // WHONTO-94: 第二轮 discover 的响应必须带上滞留映射清单,把静默断裂变成显式报告
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);

        // 第二轮 discover 内容必须真实变化(新增 dept_code 列), 否则指纹短路不再产生滞留映射
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));

        String secondDiscovery = mockMvc.perform(
                        post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                                DRP_PROJECT_ID, fixture.sourceId())
                                .with(csrf())
                                .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.strandedMappings").isArray())
                .andReturn().getResponse().getContentAsString();

        assertThat(secondDiscovery).contains("\"strandedMappings\":[{");
        assertThat(secondDiscovery).contains(mappingId);
        assertThat(secondDiscovery).contains("\"mappingSchemaSnapshotId\":\"" + fixture.snapshotId() + "\"");
        assertThat(secondDiscovery).contains("\"status\":\"DRAFT\"");
    }

    @Test
    void listFieldsAcceptsSchemaSnapshotFilter() throws Exception {
        // WHONTO-94: 映射详情按映射自身快照解析字段;不传参数仍返回当前快照
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);

        // 第一轮快照下有 id/amount 两个字段
        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields?schemaSnapshotId={snapshot}",
                        DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", org.hamcrest.Matchers.hasItems("id", "amount")));

        // 第二轮 discover 后: 按旧快照查询仍返回旧字段(含旧 ID),按当前查询返回新 ID
        // 内容必须真实变化(新增 dept_code 列), 否则指纹短路不再推进快照
        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));
        String secondDiscovery = mockMvc.perform(
                        post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                                DRP_PROJECT_ID, fixture.sourceId())
                                .with(csrf())
                                .cookie(adminToken))
                .andReturn().getResponse().getContentAsString();
        String newSnapshotId = JsonPath.read(secondDiscovery, "$.data.snapshotId");

        String oldSnapshotFields = mockMvc.perform(
                        get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields?schemaSnapshotId={snapshot}",
                                DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId())
                                .with(csrf())
                                .cookie(adminToken))
                .andReturn().getResponse().getContentAsString();
        assertThat(oldSnapshotFields).contains(fixture.idFieldId());

        String newSnapshotFields = mockMvc.perform(
                        get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields?schemaSnapshotId={snapshot}",
                                DRP_PROJECT_ID, fixture.datasetId(), newSnapshotId)
                                .with(csrf())
                                .cookie(adminToken))
                .andReturn().getResponse().getContentAsString();
        assertThat(newSnapshotFields).doesNotContain(fixture.idFieldId());

        // 不传参数 = 当前快照(与 newSnapshotFields 一致)
        mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID, fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].schemaSnapshotId").value(newSnapshotId));
    }

    @Test
    void unchangedRediscoveryDoesNotStrandDraftMapping() throws Exception {
        // 2026-10-27 指纹短路: 相同内容重复 discover 不推进快照, DRAFT 映射不被 MAPPING_SCHEMA_OUTDATED 拦截
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                        DRP_PROJECT_ID, fixture.sourceId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.snapshotId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.strandedMappings").isEmpty());

        activateMapping(adminToken, DRP_PROJECT_ID, mappingId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void createsMappingWithIncrementalAndConflictPolicies() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String operationFieldId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal
                ) VALUES (?, ?, ?, ?, 'cdc_operation', 'CDC operation', 'STRING', false, 99)
                """, operationFieldId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"增量合同映射",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "operationFieldId":"%s",
                                  "missingRowPolicy":"DELETE_CONTRIBUTION",
                                  "sourcePriority":20,
                                  "conflictPolicy":"REJECT",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PROPERTY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), fixture.objectTypeId(), fixture.snapshotId(), operationFieldId,
                                fixture.idFieldId(), fixture.idPropertyId(),
                                fixture.amountFieldId(), fixture.amountPropertyId()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationFieldId").value(operationFieldId))
                .andExpect(jsonPath("$.data.missingRowPolicy").value("DELETE_CONTRIBUTION"))
                .andExpect(jsonPath("$.data.sourcePriority").value(20))
                .andExpect(jsonPath("$.data.conflictPolicy").value("REJECT"));
    }

    @Test
    void createsReturnsAndActivatesOutgoingLinkMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String targetObjectTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_supplier_mapping", "M2 供应商映射对象"
        );
        String targetIdentityPropertyId = createProperty(
                adminToken, DRP_PROJECT_ID, targetObjectTypeId,
                "contract_id", "供应商编号", "string", true, 1
        );
        String linkTypeId = createLinkType(
                adminToken,
                DRP_PROJECT_ID,
                "m2_contract_supplier_link",
                fixture.objectTypeId(),
                targetObjectTypeId
        );

        String body = """
                {
                  "name": "合同供应商关系映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ],
                  "linkMappings": [
                    {"linkTypeId": "%s", "sourceFieldId": "%s", "direction": "OUTGOING", "orphanPolicy": "DEFER"}
                  ]
                }
                """.formatted(
                fixture.datasetId(), fixture.objectTypeId(), fixture.snapshotId(),
                fixture.idFieldId(), fixture.idPropertyId(), linkTypeId, fixture.idFieldId()
        );

        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linkMappings.length()").value(1))
                .andExpect(jsonPath("$.data.linkMappings[0].linkTypeId").value(linkTypeId))
                .andExpect(jsonPath("$.data.linkMappings[0].sourceFieldId").value(fixture.idFieldId()))
                .andExpect(jsonPath("$.data.linkMappings[0].direction").value("OUTGOING"))
                .andExpect(jsonPath("$.data.linkMappings[0].referencedObjectTypeId").value(targetObjectTypeId))
                .andExpect(jsonPath("$.data.linkMappings[0].referencedIdentityPropertyId").value(targetIdentityPropertyId))
                .andExpect(jsonPath("$.data.linkMappings[0].orphanPolicy").value("DEFER"))
                .andReturn().getResponse().getContentAsString();
        String mappingId = JsonPath.read(response, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.linkMappings.length()").value(1));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linkMappings[0].linkTypeId").value(linkTypeId));
    }

    @Test
    void validationRejectsStructuredLinkReferenceField() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        jdbcTemplate.update(
                "UPDATE data_field SET data_type = 'JSON' WHERE project_id = ? AND id = ?",
                DRP_PROJECT_ID,
                fixture.idFieldId()
        );
        String targetObjectTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_supplier_mapping", "M2 供应商映射对象"
        );
        createProperty(
                adminToken, DRP_PROJECT_ID, targetObjectTypeId,
                "contract_id", "供应商编号", "string", true, 1
        );
        String linkTypeId = createLinkType(
                adminToken,
                DRP_PROJECT_ID,
                "m2_contract_supplier_link",
                fixture.objectTypeId(),
                targetObjectTypeId
        );

        String mappingId = createLinkMapping(adminToken, fixture, linkTypeId, fixture.idFieldId());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.errors[*]", hasItem("关系引用字段必须是标量类型: id")));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_VALIDATION_FAILED"));
    }

    @Test
    void validationRejectsIncompatibleLinkIdentityType() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String targetObjectTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_supplier_mapping", "M2 供应商映射对象"
        );
        createProperty(
                adminToken, DRP_PROJECT_ID, targetObjectTypeId,
                "contract_id", "供应商编号", "number", true, 1
        );
        String linkTypeId = createLinkType(
                adminToken,
                DRP_PROJECT_ID,
                "m2_contract_supplier_link",
                fixture.objectTypeId(),
                targetObjectTypeId
        );

        String mappingId = createLinkMapping(adminToken, fixture, linkTypeId, fixture.idFieldId());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.errors[*]", hasItem(
                        "关系引用字段 id 类型 STRING 与目标身份属性 contract_id 类型 number 不兼容"
                )));
    }

    @Test
    void rejectsDatasetMappingFieldOutsideSchemaSnapshot() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String otherSnapshotId = "73000000-0000-0000-0000-000000000099";
        String otherFieldId = "74000000-0000-0000-0000-000000000099";

        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by, created_at)
                VALUES (?, ?, ?, '{}', ?, TIMESTAMP '2000-01-01 00:00:00')
                """, otherSnapshotId, DRP_PROJECT_ID, fixture.sourceId(), ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal, raw_type
                )
                VALUES (?, ?, ?, ?, 'rogue_field', 'Rogue Field', 'STRING', true, 99, 'varchar')
                """, otherFieldId, DRP_PROJECT_ID, fixture.datasetId(), otherSnapshotId);

        String body = """
                {
                  "name": "错误快照字段映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                otherFieldId,
                fixture.idPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATA_FIELD_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Data field not found"));
    }

    @Test
    void rejectsMappingWithoutRequiredDatasetSnapshotOrSourceFieldIds() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);

        String missingDatasetBody = """
                {
                  "name": "坏映射缺数据集",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ]
                }
                """.formatted(
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idFieldId(),
                fixture.idPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missingDatasetBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        String missingSnapshotBody = """
                {
                  "name": "坏映射缺快照",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.idFieldId(),
                fixture.idPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missingSnapshotBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_MAPPING_REQUEST"))
                .andExpect(jsonPath("$.message").value("Dataset schema mapping requires datasetId and schemaSnapshotId"));

        String missingSourceFieldBody = """
                {
                  "name": "坏映射缺字段",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missingSourceFieldBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void analystCanReadAndValidateButCannotCreateOrActivateMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        var analystToken = TestAuth.session(mockMvc, "analyst", "viewer123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem(mappingId)));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        String createBody = validMappingBody(fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void validationRejectsMissingPrimaryKeyAndTypeMismatch() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String body = """
                {
                  "name": "坏映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PROPERTY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idFieldId(),
                fixture.amountPropertyId()
        );
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String mappingId = JsonPath.read(response, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.errors[*]", hasItem("至少需要一个主键字段映射")))
                .andExpect(jsonPath("$.data.errors[*]", hasItem("字段 id 类型 STRING 与目标属性 amount 类型 number 不兼容")));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_VALIDATION_FAILED"));
    }

    @Test
    void validationRejectsFieldOutsideSchemaSnapshot() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        String otherSnapshotId = "73000000-0000-0000-0000-000000000098";
        String otherFieldId = "74000000-0000-0000-0000-000000000098";

        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by, created_at)
                VALUES (?, ?, ?, '{}', ?, TIMESTAMP '2000-01-01 00:00:00')
                """, otherSnapshotId, DRP_PROJECT_ID, fixture.sourceId(), ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal, raw_type
                )
                VALUES (?, ?, ?, ?, 'rogue_field', 'Rogue Field', 'STRING', false, 99, 'varchar')
                """, otherFieldId, DRP_PROJECT_ID, fixture.datasetId(), otherSnapshotId);
        jdbcTemplate.update("""
                UPDATE ontology_mapping_field
                SET source_field_id = ?
                WHERE project_id = ?
                  AND mapping_id = ?
                  AND field_role = 'PRIMARY_KEY'
                """, otherFieldId, DRP_PROJECT_ID, mappingId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/validate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.errors[*]", hasItem("源字段不属于映射 Schema 快照: rogue_field")));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_VALIDATION_FAILED"));
    }

    @Test
    void acceptsReferenceKeyAndEventTimestampRoles() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String body = """
                {
                  "name": "合同扩展角色映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PROPERTY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "REFERENCE_KEY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "EVENT_TIMESTAMP"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idFieldId(),
                fixture.idPropertyId(),
                fixture.amountFieldId(),
                fixture.amountPropertyId(),
                fixture.idFieldId(),
                fixture.referencePropertyId(),
                fixture.amountFieldId(),
                fixture.eventTimestampPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fields[*].fieldRole", hasItem("REFERENCE_KEY")))
                .andExpect(jsonPath("$.data.fields[*].fieldRole", hasItem("EVENT_TIMESTAMP")));
    }

    @Test
    void rejectsCrossProjectPropertyReferences() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture drpFixture = createFixture(adminToken, DRP_PROJECT_ID);
        Fixture otherProjectFixture = createFixture(adminToken, OTHER_PROJECT_ID);
        String body = """
                {
                  "name": "跨项目映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ]
                }
                """.formatted(
                drpFixture.datasetId(),
                drpFixture.objectTypeId(),
                drpFixture.snapshotId(),
                drpFixture.idFieldId(),
                otherProjectFixture.idPropertyId()
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_PROPERTY_NOT_FOUND"));
    }

    @Test
    void unknownMappingReturnsNotFound() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}",
                        DRP_PROJECT_ID,
                        "99999999-0000-0000-0000-000000000999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_MAPPING_NOT_FOUND"));
    }

    @Test
    void preparesShadowDraftByRebasingCurrentFieldCodes() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(new DiscoveredSchema(
                List.of(new DiscoveredDataset(
                        "contract",
                        "Contract",
                        "TABLE",
                        "drp.contract",
                        List.of(
                                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
                        )
                )),
                "{\"rawSchemaJson\":\"schema-v2\"}"
        ));
        String discoveryResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                        DRP_PROJECT_ID,
                        fixture.sourceId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String nextSnapshotId = JsonPath.read(discoveryResponse, "$.data.snapshotId");
        String fieldsResponse = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String nextIdFieldId = idByCode(fieldsResponse, "id");
        String nextAmountFieldId = idByCode(fieldsResponse, "amount");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mappingId").value(mappingId))
                .andExpect(jsonPath("$.data.created").value(true))
                .andExpect(jsonPath("$.data.rebased").value(true))
                .andExpect(jsonPath("$.data.sourceSchemaSnapshotId").value(fixture.snapshotId()))
                .andExpect(jsonPath("$.data.targetSchemaSnapshotId").value(nextSnapshotId))
                .andExpect(jsonPath("$.data.matchedFieldCount").value(2))
                .andExpect(jsonPath("$.data.draft.schemaSnapshotId").value(nextSnapshotId))
                .andExpect(jsonPath(
                        "$.data.draft.fields[?(@.targetPropertyId == '%s')].sourceFieldId",
                        fixture.idPropertyId()
                ).value(hasItem(nextIdFieldId)))
                .andExpect(jsonPath(
                        "$.data.draft.fields[?(@.targetPropertyId == '%s')].sourceFieldId",
                        fixture.amountPropertyId()
                ).value(hasItem(nextAmountFieldId)))
                .andExpect(jsonPath("$.data.warnings.length()").value(0));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping WHERE project_id = ? AND id = ? AND status = 'ACTIVE'",
                Integer.class,
                DRP_PROJECT_ID,
                mappingId
        )).isEqualTo(1);
    }

    @Test
    void rebasesExistingShadowDraftAfterAnotherSchemaDiscovery() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));
        String secondSnapshotId = discoverSnapshot(adminToken, fixture);
        String firstPrepare = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID,
                        mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String draftId = JsonPath.read(firstPrepare, "$.data.draft.id");

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar"),
                new DiscoveredField("region_code", "Region Code", "STRING", true, 4, "varchar")
        ));
        String thirdSnapshotId = discoverSnapshot(adminToken, fixture);
        String currentFields = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String thirdIdFieldId = idByCode(currentFields, "id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(false))
                .andExpect(jsonPath("$.data.rebased").value(true))
                .andExpect(jsonPath("$.data.sourceSchemaSnapshotId").value(secondSnapshotId))
                .andExpect(jsonPath("$.data.targetSchemaSnapshotId").value(thirdSnapshotId))
                .andExpect(jsonPath("$.data.draft.id").value(draftId))
                .andExpect(jsonPath("$.data.draft.schemaSnapshotId").value(thirdSnapshotId))
                .andExpect(jsonPath(
                        "$.data.draft.fields[?(@.targetPropertyId == '%s')].sourceFieldId",
                        fixture.idPropertyId()
                ).value(hasItem(thirdIdFieldId)));

        String rebasedAuditPayload = jdbcTemplate.queryForObject("""
                SELECT payload_json
                FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'ONTOLOGY_MAPPING_DRAFT_REBASED'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class, DRP_PROJECT_ID, mappingId);
        rebasedAuditPayload = normalizedAuditPayload(rebasedAuditPayload);
        assertThat((String) JsonPath.read(rebasedAuditPayload, "$.mappingId")).isEqualTo(mappingId);
        assertThat((String) JsonPath.read(rebasedAuditPayload, "$.sourceSchemaSnapshotId")).isEqualTo(secondSnapshotId);
        assertThat((String) JsonPath.read(rebasedAuditPayload, "$.targetSchemaSnapshotId")).isEqualTo(thirdSnapshotId);
        assertThat((Integer) JsonPath.read(rebasedAuditPayload, "$.matchedFieldCount")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(rebasedAuditPayload, "$.matchedLinkCount")).isEqualTo(0);
        assertThat(JsonPath.<List<String>>read(rebasedAuditPayload, "$.warningCodes")).isEmpty();
        assertThat(rebasedAuditPayload.length()).isLessThan(1024);
        assertThat(rebasedAuditPayload).doesNotContain(
                fixture.idFieldId(), fixture.amountFieldId(), thirdIdFieldId, "rawSchemaJson", "sourceRow"
        );

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping_draft WHERE project_id = ? AND mapping_id = ?",
                Integer.class,
                DRP_PROJECT_ID,
                mappingId
        )).isEqualTo(1);
    }

    @Test
    void warnsAndOmitsMissingOrIncompatibleRebasedFields() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String legacyFieldId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal, raw_type
                ) VALUES (?, ?, ?, ?, 'legacy_ref', 'Legacy Reference', 'STRING', true, 3, 'varchar')
                """, legacyFieldId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId());
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"含旧字段的合同映射",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PROPERTY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"REFERENCE_KEY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), fixture.objectTypeId(), fixture.snapshotId(),
                                fixture.idFieldId(), fixture.idPropertyId(),
                                fixture.amountFieldId(), fixture.amountPropertyId(),
                                legacyFieldId, fixture.referencePropertyId()
                        )))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String mappingId = JsonPath.read(response, "$.data.id");
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "STRING", true, 2, "varchar")
        ));
        String currentSnapshotId = discoverSnapshot(adminToken, fixture);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matchedFieldCount").value(1))
                .andExpect(jsonPath("$.data.draft.fields.length()").value(1))
                .andExpect(jsonPath("$.data.warnings[*].code", hasItem("FIELD_NOT_FOUND")))
                .andExpect(jsonPath("$.data.warnings[*].code", hasItem("FIELD_TYPE_INCOMPATIBLE")))
                .andExpect(jsonPath(
                        "$.data.warnings[?(@.targetPropertyId == '%s')].sourceFieldCode",
                        fixture.referencePropertyId()
                ).value(hasItem("legacy_ref")))
                .andExpect(jsonPath(
                        "$.data.warnings[?(@.targetPropertyId == '%s')].sourceFieldCode",
                        fixture.amountPropertyId()
                ).value(hasItem("amount")));
        String createdAuditPayload = jdbcTemplate.queryForObject("""
                SELECT payload_json
                FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'ONTOLOGY_MAPPING_DRAFT_CREATED'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class, DRP_PROJECT_ID, mappingId);
        createdAuditPayload = normalizedAuditPayload(createdAuditPayload);
        assertThat((String) JsonPath.read(createdAuditPayload, "$.mappingId")).isEqualTo(mappingId);
        assertThat((String) JsonPath.read(createdAuditPayload, "$.sourceSchemaSnapshotId")).isEqualTo(fixture.snapshotId());
        assertThat((String) JsonPath.read(createdAuditPayload, "$.targetSchemaSnapshotId")).isEqualTo(currentSnapshotId);
        assertThat((Integer) JsonPath.read(createdAuditPayload, "$.matchedFieldCount")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(createdAuditPayload, "$.matchedLinkCount")).isEqualTo(0);
        List<String> createdWarningCodes = JsonPath.read(createdAuditPayload, "$.warningCodes");
        assertThat(createdWarningCodes).containsExactlyInAnyOrder("FIELD_NOT_FOUND", "FIELD_TYPE_INCOMPATIBLE");
        assertThat(createdAuditPayload.length()).isLessThan(1024);
        assertThat(createdAuditPayload).doesNotContain(
                fixture.idFieldId(), fixture.amountFieldId(), legacyFieldId, "rawSchemaJson", "sourceRow"
        );
    }

    @Test
    void shadowSavePrunesOnlyWarningsResolvedByValidDraftBindings() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String legacyFieldId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal, raw_type
                ) VALUES (?, ?, ?, ?, 'legacy_ref', 'Legacy Reference', 'STRING', true, 3, 'varchar')
                """, legacyFieldId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId());
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"含旧字段的合同映射",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PROPERTY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"REFERENCE_KEY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), fixture.objectTypeId(), fixture.snapshotId(),
                                fixture.idFieldId(), fixture.idPropertyId(),
                                fixture.amountFieldId(), fixture.amountPropertyId(),
                                legacyFieldId, fixture.referencePropertyId()
                        )))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String mappingId = JsonPath.read(response, "$.data.id");
        activateMapping(adminToken, DRP_PROJECT_ID, mappingId).andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "STRING", true, 2, "varchar")
        ));
        String currentSnapshotId = discoverSnapshot(adminToken, fixture);
        String currentFields = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String currentIdFieldId = idByCode(currentFields, "id");
        String prepared = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        jdbcTemplate.update(
                "UPDATE ontology_mapping SET updated_at = DATEADD('SECOND', 1, updated_at) WHERE project_id = ? AND id = ?",
                DRP_PROJECT_ID,
                mappingId
        );
        String staleReprepare = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rebased").value(true))
                .andExpect(jsonPath("$.data.warnings.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        String baseMappingUpdatedAt = JsonPath.read(staleReprepare, "$.data.draft.baseMappingUpdatedAt");

        String resolvedLegacyFieldId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal, raw_type
                ) VALUES (?, ?, ?, ?, 'legacy_ref', 'Legacy Reference', 'STRING', true, 3, 'varchar')
                """, resolvedLegacyFieldId, DRP_PROJECT_ID, fixture.datasetId(), currentSnapshotId);
        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"部分修复的合同映射",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"REFERENCE_KEY"}
                                  ],
                                  "linkMappings":[],
                                  "baseMappingUpdatedAt":"%s"
                                }
                                """.formatted(
                                currentSnapshotId,
                                currentIdFieldId, fixture.idPropertyId(),
                                resolvedLegacyFieldId, fixture.referencePropertyId(),
                                baseMappingUpdatedAt
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings.length()").value(1))
                .andExpect(jsonPath("$.data.warnings[0].code").value("FIELD_TYPE_INCOMPATIBLE"))
                .andExpect(jsonPath("$.data.warnings[0].targetPropertyId").value(fixture.amountPropertyId()));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warnings.length()").value(1))
                .andExpect(jsonPath("$.data.warnings[0].code").value("FIELD_TYPE_INCOMPATIBLE"));
        String auditPayload = jdbcTemplate.queryForObject("""
                SELECT CAST(payload_json AS VARCHAR)
                FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'ONTOLOGY_MAPPING_DRAFT_UPDATED'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class, DRP_PROJECT_ID, mappingId);
        assertThat(auditPayload)
                .contains("FIELD_TYPE_INCOMPATIBLE")
                .doesNotContain("FIELD_NOT_FOUND");

        jdbcTemplate.update(
                "UPDATE ontology_mapping SET updated_at = DATEADD('SECOND', 1, updated_at) WHERE project_id = ? AND id = ?",
                DRP_PROJECT_ID,
                mappingId
        );
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rebased").value(true))
                .andExpect(jsonPath("$.data.warnings.length()").value(1))
                .andExpect(jsonPath("$.data.warnings[0].code").value("FIELD_TYPE_INCOMPATIBLE"));
    }

    @Test
    void consumesNewestCompatibleLegacyDraftWhenPreparingActiveMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String activeMappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, activeMappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));
        String currentSnapshotId = discoverSnapshot(adminToken, fixture);
        String currentFields = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String currentIdFieldId = idByCode(currentFields, "id");
        String deptCodeFieldId = idByCode(currentFields, "dept_code");
        String olderLegacyResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings",
                        DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"更早的遗留草稿",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), fixture.objectTypeId(), currentSnapshotId,
                                currentIdFieldId, fixture.idPropertyId()
                        )))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String olderLegacyDraftId = JsonPath.read(olderLegacyResponse, "$.data.id");
        String legacyResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings",
                        DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"旧界面遗留员工草稿",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"REFERENCE_KEY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), fixture.objectTypeId(), currentSnapshotId,
                                currentIdFieldId, fixture.idPropertyId(),
                                deptCodeFieldId, fixture.referencePropertyId()
                        )))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String legacyDraftId = JsonPath.read(legacyResponse, "$.data.id");
        jdbcTemplate.update(
                "UPDATE ontology_mapping SET updated_at = DATEADD('SECOND', -2, CURRENT_TIMESTAMP) WHERE id = ?",
                olderLegacyDraftId
        );
        jdbcTemplate.update(
                "UPDATE ontology_mapping SET updated_at = DATEADD('SECOND', 2, CURRENT_TIMESTAMP) WHERE id = ?",
                legacyDraftId
        );
        String unrelatedObjectTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_unrelated_mapping", "M2 无关映射对象"
        );
        String unrelatedIdentityId = createProperty(
                adminToken, DRP_PROJECT_ID, unrelatedObjectTypeId,
                "contract_id", "无关编号", "string", true, 1
        );
        String unrelatedResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings",
                        DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"无关对象草稿",
                                  "datasetId":"%s",
                                  "objectTypeId":"%s",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"}
                                  ]
                                }
                                """.formatted(
                                fixture.datasetId(), unrelatedObjectTypeId, currentSnapshotId,
                                currentIdFieldId, unrelatedIdentityId
                        )))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String unrelatedDraftId = JsonPath.read(unrelatedResponse, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, activeMappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draft.name").value("旧界面遗留员工草稿"))
                .andExpect(jsonPath("$.data.matchedFieldCount").value(2))
                .andExpect(jsonPath(
                        "$.data.draft.fields[?(@.targetPropertyId == '%s')].sourceFieldId",
                        fixture.referencePropertyId()
                ).value(hasItem(deptCodeFieldId)));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ontology_mapping WHERE project_id = ? AND id = ?",
                String.class,
                DRP_PROJECT_ID,
                legacyDraftId
        )).isEqualTo("ARCHIVED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ontology_mapping WHERE project_id = ? AND id = ?",
                String.class,
                DRP_PROJECT_ID,
                olderLegacyDraftId
        )).isEqualTo("ARCHIVED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ontology_mapping WHERE project_id = ? AND id = ?",
                String.class,
                DRP_PROJECT_ID,
                unrelatedDraftId
        )).isEqualTo("DRAFT");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM ontology_mapping WHERE project_id = ? AND id = ?",
                String.class,
                DRP_PROJECT_ID,
                activeMappingId
        )).isEqualTo("ACTIVE");

        applyDraft(adminToken, DRP_PROJECT_ID, activeMappingId).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, activeMappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draft.name").value("旧界面遗留员工草稿"));
    }

    @Test
    void appliesShadowDraftWithoutChangingMappingIdentity() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        when(integrationAdapter.discoverSchema(any(DataSourceConfig.class))).thenReturn(discoveredSchemaWithFields(
                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric"),
                new DiscoveredField("dept_code", "Department Code", "STRING", true, 3, "varchar")
        ));
        String currentSnapshotId = discoverSnapshot(adminToken, fixture);
        String currentFields = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/datasets/{datasetId}/fields",
                        DRP_PROJECT_ID,
                        fixture.datasetId())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String currentIdFieldId = idByCode(currentFields, "id");
        String currentAmountFieldId = idByCode(currentFields, "amount");
        String deptCodeFieldId = idByCode(currentFields, "dept_code");
        String departmentTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_department_mapping", "M2 部门映射对象"
        );
        String departmentIdentityId = createProperty(
                adminToken, DRP_PROJECT_ID, departmentTypeId,
                "contract_id", "部门编号", "string", true, 1
        );
        String containsEmployeeLinkId = createLinkType(
                adminToken,
                DRP_PROJECT_ID,
                "m2_contract_department_link",
                fixture.objectTypeId(),
                departmentTypeId
        );
        String originalLinkMappingId = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO ontology_link_mapping (
                    id, project_id, mapping_id, link_type_id, source_field_id, direction,
                    referenced_object_type_id, referenced_identity_property_id, orphan_policy
                ) VALUES (?, ?, ?, ?, ?, 'OUTGOING', ?, ?, 'DEFER')
                """, originalLinkMappingId, DRP_PROJECT_ID, mappingId, containsEmployeeLinkId,
                fixture.idFieldId(), departmentTypeId, departmentIdentityId);
        String prepareResponse = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID,
                        mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String baseMappingUpdatedAt = JsonPath.read(prepareResponse, "$.data.draft.baseMappingUpdatedAt");

        String draftBody = """
                {
                  "name":"合同员工关系映射",
                  "schemaSnapshotId":"%s",
                  "fields":[
                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"},
                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PROPERTY"}
                  ],
                  "linkMappings":[
                    {"linkTypeId":"%s","sourceFieldId":"%s","direction":"OUTGOING","orphanPolicy":"DEFER"}
                  ],
                  "missingRowPolicy":"RETAIN",
                  "sourcePriority":0,
                  "conflictPolicy":"PRIORITY",
                  "baseMappingUpdatedAt":"%s"
                }
                """.formatted(
                currentSnapshotId,
                currentIdFieldId, fixture.idPropertyId(),
                currentAmountFieldId, fixture.amountPropertyId(),
                containsEmployeeLinkId, deptCodeFieldId,
                baseMappingUpdatedAt
        );
        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linkMappings[0].sourceFieldId").value(deptCodeFieldId))
                .andExpect(jsonPath("$.data.linkMappings[0].referencedObjectTypeId").value(departmentTypeId))
                .andExpect(jsonPath("$.data.linkMappings[0].referencedIdentityPropertyId").value(departmentIdentityId));
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/validate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));

        String historicalDatasetVersionId = UUID.randomUUID().toString();
        String historicalFunnelRunId = UUID.randomUUID().toString();
        String historicalOntologyVersionId = UUID.randomUUID().toString();
        String historicalObjectId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                    VALUES (?, ?, 997, '{}' FORMAT JSON, ?)
                    """, historicalOntologyVersionId, DRP_PROJECT_ID, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO dataset_version (
                        id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                        data_locator_json, created_by
                    ) VALUES (?, ?, ?, 997, ?, 'CONSUMED', NULL, '{}' FORMAT JSON, ?)
                    """, historicalDatasetVersionId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId(), ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO funnel_run (
                        id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                        status, active_slot, attempt_no, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, 'SUCCEEDED', NULL, 1, ?)
                    """, historicalFunnelRunId, DRP_PROJECT_ID, historicalDatasetVersionId, mappingId,
                    fixture.objectTypeId(), historicalOntologyVersionId, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO object_record (
                        id, project_id, object_type_id, ontology_version_id, primary_key, base_properties,
                        effective_properties, content_hash, source_version
                    ) VALUES (?, ?, ?, ?, 'contract-1', '{"contract_id":"contract-1"}' FORMAT JSON,
                              '{"contract_id":"contract-1"}' FORMAT JSON, repeat('0', 64), ?)
                    """, historicalObjectId, DRP_PROJECT_ID, fixture.objectTypeId(), historicalOntologyVersionId,
                    historicalDatasetVersionId);
            jdbcTemplate.update("""
                    INSERT INTO object_source_state (
                        id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,
                        source_version, source_run_id, source_priority, conflict_policy, last_seen_at
                    ) VALUES (?, ?, ?, ?, 'contract-1', '{"contract_id":"contract-1"}' FORMAT JSON,
                              ?, ?, 0, 'PRIORITY', CURRENT_TIMESTAMP)
                    """, UUID.randomUUID().toString(), DRP_PROJECT_ID, historicalObjectId, mappingId,
                    historicalDatasetVersionId, historicalFunnelRunId);
            jdbcTemplate.update("""
                    INSERT INTO object_property_contribution (
                        id, project_id, object_record_id, mapping_id, property_code, value_json,
                        source_version, source_run_id, source_priority, conflict_policy, winner
                    ) VALUES (?, ?, ?, ?, 'contract_id', '"contract-1"' FORMAT JSON, ?, ?, 0, 'PRIORITY', TRUE)
                    """, UUID.randomUUID().toString(), DRP_PROJECT_ID, historicalObjectId, mappingId,
                    historicalDatasetVersionId, historicalFunnelRunId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/apply",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(mappingId))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.schemaSnapshotId").value(currentSnapshotId))
                .andExpect(jsonPath("$.data.linkMappings[0].sourceFieldId").value(deptCodeFieldId));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping_draft WHERE project_id = ? AND mapping_id = ?",
                Integer.class,
                DRP_PROJECT_ID,
                mappingId
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM ontology_link_mapping WHERE project_id = ? AND mapping_id = ? AND link_type_id = ?",
                String.class,
                DRP_PROJECT_ID,
                mappingId,
                containsEmployeeLinkId
        )).isEqualTo(originalLinkMappingId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(mapping_id AS VARCHAR) FROM funnel_run WHERE id = ?",
                String.class,
                historicalFunnelRunId
        )).isEqualTo(mappingId);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT CAST(fr.mapping_id AS VARCHAR)
                FROM dataset_version dv
                JOIN funnel_run fr ON fr.dataset_version_id = dv.id
                WHERE dv.id = ?
                """, String.class, historicalDatasetVersionId)).isEqualTo(mappingId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(mapping_id AS VARCHAR) FROM object_source_state WHERE object_record_id = ?",
                String.class,
                historicalObjectId
        )).isEqualTo(mappingId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT CAST(mapping_id AS VARCHAR) FROM object_property_contribution WHERE object_record_id = ?",
                String.class,
                historicalObjectId
        )).isEqualTo(mappingId);
        String applyAuditPayload = jdbcTemplate.queryForObject("""
                SELECT CAST(payload_json AS VARCHAR)
                FROM audit_event
                WHERE project_id = ? AND resource_id = ? AND event_type = 'ONTOLOGY_MAPPING_DRAFT_APPLIED'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class, DRP_PROJECT_ID, mappingId);
        assertThat(applyAuditPayload)
                .contains("sourceSchemaSnapshotId", fixture.snapshotId())
                .contains("targetSchemaSnapshotId", currentSnapshotId)
                .contains("mappingId", mappingId, "fieldCount", "linkMappingCount")
                .doesNotContain("sourceRow");
        } finally {
            jdbcTemplate.update("DELETE FROM object_property_contribution WHERE object_record_id = ?", historicalObjectId);
            jdbcTemplate.update("DELETE FROM object_source_state WHERE object_record_id = ?", historicalObjectId);
            jdbcTemplate.update("DELETE FROM object_record WHERE id = ?", historicalObjectId);
            jdbcTemplate.update("DELETE FROM funnel_run WHERE id = ?", historicalFunnelRunId);
            jdbcTemplate.update("DELETE FROM dataset_version WHERE id = ?", historicalDatasetVersionId);
            jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", historicalOntologyVersionId);
        }
    }

    @Test
    void rejectsRemovingRelationshipMappingsWithRuntimeCandidatesAndRetainsTheDraft() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String targetObjectTypeId = createObjectType(
                adminToken, DRP_PROJECT_ID, "m2_runtime_reference_target", "运行时引用目标"
        );
        String targetIdentityPropertyId = createProperty(
                adminToken, DRP_PROJECT_ID, targetObjectTypeId,
                "contract_id", "目标编号", "string", true, 1
        );
        String linkTypeId = createLinkType(
                adminToken,
                DRP_PROJECT_ID,
                "m2_runtime_reference_link",
                fixture.objectTypeId(),
                targetObjectTypeId
        );
        String mappingId = createLinkMapping(adminToken, fixture, linkTypeId, fixture.idFieldId());
        activateMapping(adminToken, DRP_PROJECT_ID, mappingId).andExpect(status().isOk());
        Map<String, Object> activeHeaderBefore = jdbcTemplate.queryForMap("""
                SELECT name, schema_snapshot_id, operation_field_id, missing_row_policy, source_priority, conflict_policy
                FROM ontology_mapping
                WHERE project_id = ? AND id = ?
                """, DRP_PROJECT_ID, mappingId);
        List<Map<String, Object>> activeFieldsBefore = jdbcTemplate.queryForList("""
                SELECT source_field_id, target_property_id, field_role, transform_expression
                FROM ontology_mapping_field
                WHERE project_id = ? AND mapping_id = ?
                ORDER BY target_property_id
                """, DRP_PROJECT_ID, mappingId);
        String linkMappingId = jdbcTemplate.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM ontology_link_mapping WHERE project_id = ? AND mapping_id = ?",
                String.class,
                DRP_PROJECT_ID,
                mappingId
        );
        String draftId = prepareDraft(adminToken, DRP_PROJECT_ID, mappingId);
        String draft = mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String baseMappingUpdatedAt = JsonPath.read(draft, "$.data.baseMappingUpdatedAt");
        saveDraft(adminToken, DRP_PROJECT_ID, mappingId, """
                {
                  "name":"移除关系草稿",
                  "schemaSnapshotId":"%s",
                  "fields":[
                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"}
                  ],
                  "linkMappings":[],
                  "baseMappingUpdatedAt":"%s"
                }
                """.formatted(
                fixture.snapshotId(), fixture.idFieldId(), fixture.idPropertyId(), baseMappingUpdatedAt
        )).andExpect(status().isOk());

        String datasetVersionId = UUID.randomUUID().toString();
        String funnelRunId = UUID.randomUUID().toString();
        String ontologyVersionId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                    VALUES (?, ?, 999, '{}' FORMAT JSON, ?)
                    """, ontologyVersionId, DRP_PROJECT_ID, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO dataset_version (
                        id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                        data_locator_json, created_by
                    ) VALUES (?, ?, ?, 999, ?, 'CONSUMED', NULL, '{}' FORMAT JSON, ?)
                    """, datasetVersionId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId(), ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO funnel_run (
                        id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                        status, active_slot, attempt_no, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, 'SUCCEEDED', NULL, 1, ?)
                    """, funnelRunId, DRP_PROJECT_ID, datasetVersionId, mappingId, fixture.objectTypeId(), ontologyVersionId, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO funnel_run_link_candidate (
                        id, funnel_run_id, link_mapping_id, source_primary_key, target_primary_key, source_row_number
                    ) VALUES (?, ?, ?, 'contract-1', 'target-1', 1)
                    """, UUID.randomUUID().toString(), funnelRunId, linkMappingId);

            applyDraft(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("MAPPING_LINK_REMOVAL_IN_USE"));
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_link_mapping WHERE project_id = ? AND id = ?",
                    Integer.class,
                    DRP_PROJECT_ID,
                    linkMappingId
            )).isOne();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_mapping_draft WHERE project_id = ? AND id = ?",
                    Integer.class,
                    DRP_PROJECT_ID,
                    draftId
            )).isOne();
            assertThat(jdbcTemplate.queryForMap("""
                    SELECT name, schema_snapshot_id, operation_field_id, missing_row_policy, source_priority, conflict_policy
                    FROM ontology_mapping
                    WHERE project_id = ? AND id = ?
                    """, DRP_PROJECT_ID, mappingId)).isEqualTo(activeHeaderBefore);
            assertThat(jdbcTemplate.queryForList("""
                    SELECT source_field_id, target_property_id, field_role, transform_expression
                    FROM ontology_mapping_field
                    WHERE project_id = ? AND mapping_id = ?
                    ORDER BY target_property_id
                    """, DRP_PROJECT_ID, mappingId)).isEqualTo(activeFieldsBefore);
        } finally {
            jdbcTemplate.update("DELETE FROM funnel_run_link_candidate WHERE funnel_run_id = ?", funnelRunId);
            jdbcTemplate.update("DELETE FROM funnel_run WHERE id = ?", funnelRunId);
            jdbcTemplate.update("DELETE FROM dataset_version WHERE id = ?", datasetVersionId);
            jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ontologyVersionId);
        }
    }

    @Test
    void rejectsApplyWhilePendingOrRunningFunnelRunsUseTheMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        activateMapping(adminToken, DRP_PROJECT_ID, mappingId).andExpect(status().isOk());
        prepareDraft(adminToken, DRP_PROJECT_ID, mappingId);
        String datasetVersionId = UUID.randomUUID().toString();
        String funnelRunId = UUID.randomUUID().toString();
        String ontologyVersionId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                    VALUES (?, ?, 998, '{}' FORMAT JSON, ?)
                    """, ontologyVersionId, DRP_PROJECT_ID, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO dataset_version (
                        id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                        data_locator_json, created_by
                    ) VALUES (?, ?, ?, 998, ?, 'COMMITTED', NULL, '{}' FORMAT JSON, ?)
                    """, datasetVersionId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId(), ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO funnel_run (
                        id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                        status, active_slot, attempt_no, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 1, 1, ?)
                    """, funnelRunId, DRP_PROJECT_ID, datasetVersionId, mappingId, fixture.objectTypeId(), ontologyVersionId, ADMIN_ID);

            applyDraft(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("MAPPING_UPDATE_ACTIVE_RUN"));
            jdbcTemplate.update("UPDATE funnel_run SET status = 'RUNNING' WHERE id = ?", funnelRunId);
            applyDraft(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("MAPPING_UPDATE_ACTIVE_RUN"));
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_mapping_draft WHERE project_id = ? AND mapping_id = ?",
                    Integer.class,
                    DRP_PROJECT_ID,
                    mappingId
            )).isOne();
        } finally {
            jdbcTemplate.update("DELETE FROM funnel_run WHERE id = ?", funnelRunId);
            jdbcTemplate.update("DELETE FROM dataset_version WHERE id = ?", datasetVersionId);
            jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ontologyVersionId);
        }
    }

    @Test
    void rejectsArchiveWhilePendingOrRunningFunnelRunsUseTheMapping() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        activateMapping(adminToken, DRP_PROJECT_ID, mappingId).andExpect(status().isOk());

        String datasetVersionId = UUID.randomUUID().toString();
        String funnelRunId = UUID.randomUUID().toString();
        String ontologyVersionId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                    VALUES (?, ?, 995, '{}' FORMAT JSON, ?)
                    """, ontologyVersionId, DRP_PROJECT_ID, ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO dataset_version (
                        id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                        data_locator_json, created_by
                    ) VALUES (?, ?, ?, 995, ?, 'COMMITTED', NULL, '{}' FORMAT JSON, ?)
                    """, datasetVersionId, DRP_PROJECT_ID, fixture.datasetId(), fixture.snapshotId(), ADMIN_ID);
            jdbcTemplate.update("""
                    INSERT INTO funnel_run (
                        id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                        status, active_slot, attempt_no, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 1, 1, ?)
                    """, funnelRunId, DRP_PROJECT_ID, datasetVersionId, mappingId,
                    fixture.objectTypeId(), ontologyVersionId, ADMIN_ID);

            archiveMapping(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("MAPPING_UPDATE_ACTIVE_RUN"));

            jdbcTemplate.update("UPDATE funnel_run SET status = 'RUNNING' WHERE id = ?", funnelRunId);
            archiveMapping(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("MAPPING_UPDATE_ACTIVE_RUN"));

            assertThat(jdbcTemplate.queryForObject(
                    "SELECT status FROM ontology_mapping WHERE id = ?",
                    String.class,
                    mappingId
            )).isEqualTo("ACTIVE");

            jdbcTemplate.update("DELETE FROM funnel_run WHERE id = ?", funnelRunId);

            archiveMapping(adminToken, DRP_PROJECT_ID, mappingId)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("ARCHIVED"));
        } finally {
            jdbcTemplate.update("DELETE FROM funnel_run WHERE id = ?", funnelRunId);
            jdbcTemplate.update("DELETE FROM dataset_version WHERE id = ?", datasetVersionId);
            jdbcTemplate.update("DELETE FROM ontology_version WHERE id = ?", ontologyVersionId);
        }
    }

    @Test
    void updatesInitialDraftInPlaceAndRejectsDirectActiveUpdate() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);

        String updatedBody = validMappingBody(fixture).replace("合同映射", "合同映射草稿已修改");
        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatedBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(mappingId))
                .andExpect(jsonPath("$.data.name").value("合同映射草稿已修改"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping WHERE project_id = ? AND id = ?",
                Integer.class,
                DRP_PROJECT_ID,
                mappingId
        )).isOne();

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updatedBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_STATUS_INVALID"));
    }

    @Test
    void invalidShadowSaveKeepsPreviouslyPreparedDraft() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        String prepared = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String baseMappingUpdatedAt = JsonPath.read(prepared, "$.data.draft.baseMappingUpdatedAt");
        String draftId = JsonPath.read(prepared, "$.data.draft.id");
        List<String> originalSources = JsonPath.read(prepared, "$.data.draft.fields[*].sourceFieldId");

        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"无效草稿",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PRIMARY_KEY"}
                                  ],
                                  "linkMappings":[],
                                  "baseMappingUpdatedAt":"%s"
                                }
                                """.formatted(
                                fixture.snapshotId(), UUID.randomUUID(), fixture.idPropertyId(), baseMappingUpdatedAt
                        )))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATA_FIELD_NOT_FOUND"));

        String persisted = mockMvc.perform(get(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(draftId))
                .andExpect(jsonPath("$.data.name").value("合同映射"))
                .andReturn().getResponse().getContentAsString();
        List<String> persistedSources = JsonPath.read(persisted, "$.data.fields[*].sourceFieldId");
        assertThat(persistedSources).containsExactlyInAnyOrderElementsOf(originalSources);
    }

    @Test
    void validatesIncompleteDraftAndRejectsOutdatedApplyWithoutChangingActive() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        String prepared = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String baseMappingUpdatedAt = JsonPath.read(prepared, "$.data.draft.baseMappingUpdatedAt");

        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name":"允许保存但尚不完整的草稿",
                                  "schemaSnapshotId":"%s",
                                  "fields":[
                                    {"sourceFieldId":"%s","targetPropertyId":"%s","fieldRole":"PROPERTY"}
                                  ],
                                  "linkMappings":[],
                                  "baseMappingUpdatedAt":"%s"
                                }
                                """.formatted(
                                fixture.snapshotId(), fixture.amountFieldId(), fixture.amountPropertyId(),
                                baseMappingUpdatedAt
                        )))
                .andExpect(status().isOk());
        mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/validate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false))
                .andExpect(jsonPath("$.data.errors[0]").value(containsString("主键")));

        jdbcTemplate.update(
                "UPDATE ontology_mapping SET updated_at = DATEADD('SECOND', 1, updated_at) WHERE project_id = ? AND id = ?",
                DRP_PROJECT_ID,
                mappingId
        );
        mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/apply",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MAPPING_DRAFT_OUTDATED"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM ontology_mapping WHERE project_id = ? AND id = ?",
                String.class,
                DRP_PROJECT_ID,
                mappingId
        )).isEqualTo("合同映射");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_mapping_draft WHERE project_id = ? AND mapping_id = ?",
                Integer.class,
                DRP_PROJECT_ID,
                mappingId
        )).isOne();

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rebased").value(true))
                .andExpect(jsonPath("$.data.draft.baseMappingUpdatedAt").value(not(baseMappingUpdatedAt)))
                .andExpect(jsonPath("$.data.draft.name").value("允许保存但尚不完整的草稿"))
                .andExpect(jsonPath(
                        "$.data.draft.fields[?(@.targetPropertyId == '%s')].sourceFieldId",
                        fixture.amountPropertyId()
                ).value(hasItem(fixture.amountFieldId())));
    }

    @Test
    void analystCannotReadOrMutateShadowDraft() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        var analystToken = TestAuth.session(mockMvc, "analyst", "viewer123");
        Fixture fixture = createFixture(adminToken, DRP_PROJECT_ID);
        String mappingId = createValidMapping(adminToken, fixture);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/validate",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/apply",
                        DRP_PROJECT_ID, mappingId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    private Fixture createFixture(jakarta.servlet.http.Cookie token, String projectId) throws Exception {
        String sourceId = createDataSource(token, projectId);
        String discoveryResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema", projectId, sourceId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String snapshotId = JsonPath.read(discoveryResponse, "$.data.snapshotId");
        String datasetsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets", projectId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String datasetId = idByCode(datasetsResponse, "contract");
        String fieldsResponse = mockMvc.perform(get("/api/v1/projects/{projectId}/datasets/{datasetId}/fields", projectId, datasetId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String idFieldId = idByCode(fieldsResponse, "id");
        String amountFieldId = idByCode(fieldsResponse, "amount");
        String objectTypeId = createObjectType(token, projectId, "m2_contract_mapping", "M2 合同映射对象");
        String idPropertyId = createProperty(token, projectId, objectTypeId, "contract_id", "合同编号", "string", true, 1);
        String amountPropertyId = createProperty(token, projectId, objectTypeId, "amount", "合同金额", "number", false, 2);
        String referencePropertyId = createProperty(token, projectId, objectTypeId, "supplier_ref", "供应商引用", "string", false, 3);
        String eventTimestampPropertyId = createProperty(token, projectId, objectTypeId, "event_time", "事件时间", "string", false, 4);
        return new Fixture(
                projectId,
                sourceId,
                snapshotId,
                datasetId,
                idFieldId,
                amountFieldId,
                objectTypeId,
                idPropertyId,
                amountPropertyId,
                referencePropertyId,
                eventTimestampPropertyId
        );
    }

    private String createValidMapping(jakarta.servlet.http.Cookie token, Fixture fixture) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", fixture.projectId())
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validMappingBody(fixture)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private ResultActions activateMapping(jakarta.servlet.http.Cookie token, String projectId, String mappingId) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/activate", projectId, mappingId)
                .with(csrf())
                .cookie(token));
    }

    private ResultActions archiveMapping(
            jakarta.servlet.http.Cookie token,
            String projectId,
            String mappingId
    ) throws Exception {
        return mockMvc.perform(post(
                "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/archive",
                projectId,
                mappingId
        ).with(csrf()).cookie(token));
    }

    private String prepareDraft(jakarta.servlet.http.Cookie token, String projectId, String mappingId) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft", projectId, mappingId)
                        .with(csrf())
                        .cookie(token))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.draft.id");
    }

    private ResultActions saveDraft(
            jakarta.servlet.http.Cookie token,
            String projectId,
            String mappingId,
            String body
    ) throws Exception {
        return mockMvc.perform(put("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft", projectId, mappingId)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions applyDraft(jakarta.servlet.http.Cookie token, String projectId, String mappingId) throws Exception {
        return mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/apply", projectId, mappingId)
                .with(csrf())
                .cookie(token));
    }

    private String validMappingBody(Fixture fixture) {
        return """
                {
                  "name": "合同映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"},
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PROPERTY"}
                  ]
                }
                """.formatted(
                fixture.datasetId(),
                fixture.objectTypeId(),
                fixture.snapshotId(),
                fixture.idFieldId(),
                fixture.idPropertyId(),
                fixture.amountFieldId(),
                fixture.amountPropertyId()
        );
    }

    private String createDataSource(jakarta.servlet.http.Cookie token, String projectId) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", projectId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "M2 Mapping ERP",
                                  "code": "m2_mapping_erp",
                                  "type": "POSTGRES",
                                  "engine": "AIRBYTE",
                                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp\\",\\"password\\":\\"top-secret\\"}"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createObjectType(jakarta.servlet.http.Cookie token, String projectId, String code, String name) throws Exception {
        String body = """
                {"code":"%s","name":"%s","description":"测试对象","primaryKeyProperty":"contract_id"}
                """.formatted(code, name);
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", projectId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createProperty(
            jakarta.servlet.http.Cookie token,
            String projectId,
            String objectTypeId,
            String code,
            String name,
            String dataType,
            boolean required,
            int sortOrder
    ) throws Exception {
        String body = """
                {"code":"%s","name":"%s","dataType":"%s","required":%s,"ruleJson":"{}","sourceRef":"m2.%s","sortOrder":%d}
                """.formatted(code, name, dataType, required, code, sortOrder);
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", projectId, objectTypeId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createLinkType(
            jakarta.servlet.http.Cookie token,
            String projectId,
            String code,
            String sourceObjectTypeId,
            String targetObjectTypeId
    ) throws Exception {
        String body = """
                {
                  "code":"%s",
                  "name":"合同关联供应商",
                  "description":"M3.2 关系映射测试",
                  "sourceObjectTypeId":"%s",
                  "targetObjectTypeId":"%s",
                  "cardinality":"MANY_TO_ONE",
                  "ruleJson":"{}"
                }
                """.formatted(code, sourceObjectTypeId, targetObjectTypeId);
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/link-types", projectId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createLinkMapping(
            jakarta.servlet.http.Cookie token,
            Fixture fixture,
            String linkTypeId,
            String referenceFieldId
    ) throws Exception {
        String body = """
                {
                  "name": "合同供应商关系映射",
                  "datasetId": "%s",
                  "objectTypeId": "%s",
                  "schemaSnapshotId": "%s",
                  "fields": [
                    {"sourceFieldId": "%s", "targetPropertyId": "%s", "fieldRole": "PRIMARY_KEY"}
                  ],
                  "linkMappings": [
                    {"linkTypeId": "%s", "sourceFieldId": "%s", "direction": "OUTGOING", "orphanPolicy": "DEFER"}
                  ]
                }
                """.formatted(
                fixture.datasetId(), fixture.objectTypeId(), fixture.snapshotId(),
                fixture.idFieldId(), fixture.idPropertyId(), linkTypeId, referenceFieldId
        );
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology-mappings", fixture.projectId())
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String idByCode(String response, String code) {
        List<String> ids = JsonPath.read(response, "$.data[?(@.code == '" + code + "')].id");
        assertThat(ids).hasSize(1);
        return ids.get(0);
    }

    private void cleanIntegrationTables(String projectId) {
        jdbcTemplate.update("DELETE FROM ontology_mapping_draft WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_link_mapping WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_mapping_field WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_mapping WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM data_field WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND event_type LIKE 'ONTOLOGY_MAPPING_%'", projectId);
        jdbcTemplate.update("DELETE FROM data_source WHERE project_id = ? AND code = 'm2_mapping_erp'", projectId);
    }

    private String normalizedAuditPayload(String payload) {
        Object root = JsonPath.read(payload, "$");
        return root instanceof String text ? text : payload;
    }

    private void cleanOntologyTestObjects(String projectId) {
        jdbcTemplate.update("DELETE FROM ontology_link_type WHERE project_id = ? AND code LIKE 'm2_%_link'", projectId);
        jdbcTemplate.update("""
                DELETE FROM ontology_property
                WHERE project_id = ?
                  AND object_type_id IN (
                      SELECT id FROM ontology_object_type WHERE project_id = ? AND code IN ('m2_contract_mapping', 'm2_supplier_mapping', 'customer_output_mapping')
                  )
                """, projectId, projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ? AND code IN ('m2_contract_mapping', 'm2_supplier_mapping', 'customer_output_mapping')", projectId);
    }

    private DiscoveredSchema discoveredSchema() {
        return new DiscoveredSchema(
                List.of(new DiscoveredDataset(
                        "contract",
                        "Contract",
                        "TABLE",
                        "drp.contract",
                        List.of(
                                new DiscoveredField("id", "ID", "STRING", false, 1, "uuid"),
                                new DiscoveredField("amount", "Amount", "DECIMAL", true, 2, "numeric")
                        )
                )),
                "{\"rawSchemaJson\":\"schema-secret\"}"
        );
    }

    private DiscoveredSchema discoveredSchemaWithFields(DiscoveredField... fields) {
        return new DiscoveredSchema(
                List.of(new DiscoveredDataset(
                        "contract",
                        "Contract",
                        "TABLE",
                        "drp.contract",
                        List.of(fields)
                )),
                "{\"rawSchemaJson\":\"schema-next\"}"
        );
    }

    private String discoverSnapshot(jakarta.servlet.http.Cookie token, Fixture fixture) throws Exception {
        String response = mockMvc.perform(post(
                        "/api/v1/projects/{projectId}/data-sources/{sourceId}/discover-schema",
                        fixture.projectId(),
                        fixture.sourceId())
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.snapshotId");
    }

    private record Fixture(
            String projectId,
            String sourceId,
            String snapshotId,
            String datasetId,
            String idFieldId,
            String amountFieldId,
            String objectTypeId,
            String idPropertyId,
            String amountPropertyId,
            String referencePropertyId,
            String eventTimestampPropertyId
    ) {
    }
}
