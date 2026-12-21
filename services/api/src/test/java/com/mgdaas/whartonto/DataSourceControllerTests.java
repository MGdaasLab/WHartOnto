package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import com.mgdaas.whartonto.integration.adapter.ConnectionTestResult;
import com.mgdaas.whartonto.integration.adapter.DataSourceConfig;
import com.mgdaas.whartonto.integration.adapter.IntegrationAdapter;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DataSourceControllerTests {
    private static final String DRP_PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String VIEWER_ID = "00000000-0000-0000-0000-000000000902";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean(name = "mockIntegrationAdapter")
    private IntegrationAdapter integrationAdapter;

    @BeforeEach
    void cleanDataSources() {
        when(integrationAdapter.priority()).thenReturn(1000);
        when(integrationAdapter.supports(any(DataSourceConfig.class)))
                .thenAnswer(invocation -> invocation.<DataSourceConfig>getArgument(0).getType() == DataSourceType.POSTGRES);
        when(integrationAdapter.testConnection(any(DataSourceConfig.class)))
                .thenReturn(new ConnectionTestResult(true, "Connected to host=localhost password=top-secret"));
        jdbcTemplate.update("UPDATE user_account SET password_hash = ? WHERE id = ?", "{noop}admin123", ADMIN_ID);
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ? AND event_type LIKE 'DATA_SOURCE_%'", DRP_PROJECT_ID);
        jdbcTemplate.update("""
                DELETE FROM data_source
                WHERE project_id = ?
                  AND code IN (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                DRP_PROJECT_ID,
                "drp_erp",
                "viewer_forbidden",
                "drp_duplicate",
                "invalid_json",
                "failed_connection",
                "readonly_source",
                "to_update",
                "to_delete",
                "nested_extra_secret_source",
                "legacy_plaintext_source",
                "custom_nested_secret_source"
        );
        jdbcTemplate.update("DELETE FROM project_member WHERE user_id = ?", VIEWER_ID);
        jdbcTemplate.update("DELETE FROM auth_session_audit WHERE user_id = ?", VIEWER_ID);
        jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", VIEWER_ID);
        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status, password_hash) VALUES (?, ?, ?, ?, 'ACTIVE', ?)",
                VIEWER_ID,
                "viewer",
                "Data Source Viewer",
                "viewer@whartonto.local",
                "{noop}viewer123"
        );
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, ?)",
                "11000000-0000-0000-0000-000000000902",
                DRP_PROJECT_ID,
                VIEWER_ID,
                "VIEWER"
        );
        TestAuth.setLocalPassword(jdbcTemplate, "viewer", "viewer123");
    }

    @AfterEach
    void restoreAdminPasswordFallback() {
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void adminCreatesAndTestsDataSource() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String response = createDataSource(adminToken, "drp_erp")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("drp_erp"))
                .andExpect(jsonPath("$.data.engine").doesNotExist())
                .andExpect(jsonPath("$.data.configJson").doesNotExist())
                .andExpect(content().string(not(containsString("top-secret"))))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String sourceId = JsonPath.read(response, "$.data.id");

        String storedConfig = jdbcTemplate.queryForObject(
                "SELECT CAST(config_json AS VARCHAR) FROM data_source WHERE id = ?",
                String.class,
                sourceId
        );
        String storedSecret = jdbcTemplate.queryForObject(
                "SELECT secret_ref FROM data_source_secret WHERE data_source_id = ? AND secret_key = 'password'",
                String.class,
                sourceId
        );
        assertThat(storedConfig).doesNotContain("password", "top-secret");
        assertThat(storedSecret).doesNotContain("top-secret");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("drp_erp")))
                .andExpect(jsonPath("$.data[*].configJson").doesNotExist())
                .andExpect(content().string(not(containsString("top-secret"))));

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/test-connection", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.message").value("Connection test succeeded"))
                .andExpect(content().string(not(containsString("top-secret"))));

        ArgumentCaptor<DataSourceConfig> configCaptor = ArgumentCaptor.forClass(DataSourceConfig.class);
        verify(integrationAdapter, atLeastOnce()).testConnection(configCaptor.capture());
        assertThat(configCaptor.getAllValues())
                .extracting(DataSourceConfig::getConfigJson)
                .anySatisfy(config -> assertThat(config).contains("top-secret"));

        assertAuditEvent(sourceId, "DATA_SOURCE_CREATED");
        assertAuditEvent(sourceId, "DATA_SOURCE_CONNECTION_TESTED");
    }

    @Test
    void adminTestsDraftDataSourceConnectionWithoutPersistingConfig() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "type": "POSTGRES",
                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp\\",\\"password\\":\\"top-secret\\"}"
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/test-connection", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.message").value("Connection test succeeded"))
                .andExpect(content().string(not(containsString("top-secret"))));

        Integer draftAuditCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE project_id = ?
                  AND event_type = 'DATA_SOURCE_CONNECTION_TESTED'
                  AND resource_type = 'DATA_SOURCE_CONFIG'
                """, Integer.class, DRP_PROJECT_ID);
        assertThat(draftAuditCount).isEqualTo(1);
    }

    @Test
    void draftConnectionTestRejectsATypeWithoutAConnector() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "type": "REST_API",
                  "configJson": "{\\"url\\":\\"https://example.invalid\\"}"
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/test-connection", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATA_SOURCE_CONNECTOR_UNSUPPORTED"));
    }

    @Test
    void unsupportedDataSourceMethodReturnsMethodNotSupported() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/not-a-post-endpoint", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_SUPPORTED"));
    }

    @Test
    void adminUpdatesAndDeletesDataSourceWithAudit() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "to_update");
        String patchBody = """
                {
                  "name": "DRP ERP Updated",
                  "status": "DISABLED",
                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp_updated\\"}"
                }
                """;

        mockMvc.perform(patch("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("DRP ERP Updated"))
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.configJson").doesNotExist());

        mockMvc.perform(delete("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        assertAuditEvent(sourceId, "DATA_SOURCE_UPDATED");
        assertAuditEvent(sourceId, "DATA_SOURCE_DELETED");
    }

    @Test
    void updatingDataSourcePreservesReplacesAndDeletesSecretsByConfigPresence() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "to_update");
        String originalSecret = storedSecret(sourceId);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed Source\"}"))
                .andExpect(status().isOk());
        assertThat(storedSecret(sourceId)).isEqualTo(originalSecret);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configJson\":\"{\\\"host\\\":\\\"localhost\\\",\\\"password\\\":\\\"rotated-secret\\\"}\"}"))
                .andExpect(status().isOk());
        assertThat(storedSecret(sourceId)).isNotEqualTo(originalSecret).doesNotContain("rotated-secret");

        mockMvc.perform(patch("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configJson\":\"{\\\"host\\\":\\\"localhost\\\"}\"}"))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_source_secret WHERE data_source_id = ?",
                Integer.class,
                sourceId
        )).isZero();
    }

    @Test
    void viewerCannotCreateDataSource() throws Exception {
        String body = """
                {
                  "name": "Forbidden Source",
                  "code": "viewer_forbidden",
                  "type": "POSTGRES",
                  "configJson": "{}"
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.session(mockMvc, "viewer", "viewer123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    private String storedSecret(String sourceId) {
        return jdbcTemplate.queryForObject(
                "SELECT secret_ref FROM data_source_secret WHERE data_source_id = ? AND secret_key = 'password'",
                String.class,
                sourceId
        );
    }

    @Test
    void viewerCanListButCannotTestConnection() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "readonly_source");
        var viewerToken = TestAuth.session(mockMvc, "viewer", "viewer123");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("readonly_source")))
                .andExpect(jsonPath("$.data[*].configJson").doesNotExist());

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/test-connection", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(viewerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void readsSanitizedDataSourceDetailWithoutSecrets() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "readonly_source");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("readonly_source"))
                .andExpect(jsonPath("$.data.type").value("POSTGRES"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                // 新建数据源统一写入当前配置版本（IntegrationService.CURRENT_CONFIG_VERSION = 2，
                // 见 V37 密钥拆分之后的写入路径），详情接口返回持久化的版本号。
                .andExpect(jsonPath("$.data.configVersion").value(2))
                .andExpect(jsonPath("$.data.config.host").value("localhost"))
                .andExpect(jsonPath("$.data.config.database").value("drp"))
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andExpect(jsonPath("$.data.configJson").doesNotExist())
                .andExpect(jsonPath("$.data.externalBindings").doesNotExist())
                .andExpect(content().string(not(containsString("top-secret"))));
    }

    @Test
    void viewerCanReadDataSourceDetail() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "readonly_source");
        var viewerToken = TestAuth.session(mockMvc, "viewer", "viewer123");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("readonly_source"));
    }

    @Test
    void dataSourceDetailReturnsNotFoundForUnknownSource() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}",
                        DRP_PROJECT_ID,
                        "99999999-0000-0000-0000-000000000999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATA_SOURCE_NOT_FOUND"));
    }

    @Test
    void dataSourceDetailFiltersSensitiveKeysNestedInStoredConfig() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "name": "Extra Secret Source",
                  "code": "nested_extra_secret_source",
                  "type": "POSTGRES",
                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp\\",\\"token\\":\\"api-token-secret\\",\\"extra\\":{\\"password\\":\\"nested-secret\\",\\"region\\":\\"cn\\"}}"
                }
                """;
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sourceId = JsonPath.read(response, "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.config.host").value("localhost"))
                .andExpect(jsonPath("$.data.config.token").doesNotExist())
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andExpect(jsonPath("$.data.config.extra.region").value("cn"))
                .andExpect(jsonPath("$.data.config.extra.password").doesNotExist())
                .andExpect(content().string(not(containsString("api-token-secret"))))
                .andExpect(content().string(not(containsString("nested-secret"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void dataSourceDetailFiltersPlaintextConfigFromLegacyRows() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String legacySourceId = "12000000-0000-0000-0000-000000000501";
        jdbcTemplate.update("""
                INSERT INTO data_source (
                    id, project_id, name, code, type, config_json, external_ref_json, config_version, status, created_by
                ) VALUES (?, ?, 'Legacy Plaintext Source', 'legacy_plaintext_source', 'POSTGRES', ?, '{}', 1, 'ACTIVE', ?)
                """,
                UUID.fromString(legacySourceId),
                UUID.fromString(DRP_PROJECT_ID),
                "{\"host\":\"legacy\",\"password\":\"legacy-secret\"}",
                UUID.fromString(ADMIN_ID)
        );

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, legacySourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.configVersion").value(1))
                .andExpect(jsonPath("$.data.config.host").value("legacy"))
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andExpect(content().string(not(containsString("legacy-secret"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void dataSourceDetailFiltersSensitiveCustomParametersRecursively() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "name": "Custom Connector Source",
                  "code": "custom_nested_secret_source",
                  "type": "CUSTOM",
                  "configJson": "{\\"connectorName\\":\\"crm\\",\\"endpoint\\":\\"https://crm\\",\\"parameters\\":{\\"apiToken\\":\\"param-token-secret\\",\\"nested\\":{\\"password\\":\\"nested-param-secret\\",\\"region\\":\\"cn\\"}}}"
                }
                """;
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String sourceId = JsonPath.read(response, "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.config.connectorName").value("crm"))
                .andExpect(jsonPath("$.data.config.parameters.nested.region").value("cn"))
                .andExpect(jsonPath("$.data.config.parameters.apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.config.parameters.nested.password").doesNotExist())
                .andExpect(content().string(not(containsString("param-token-secret"))))
                .andExpect(content().string(not(containsString("nested-param-secret"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void createRejectsDuplicateCode() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        createDataSource(adminToken, "drp_duplicate").andExpect(status().isOk());

        createDataSource(adminToken, "drp_duplicate")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DATA_SOURCE_CODE_EXISTS"));
    }

    @Test
    void createRejectsInvalidConfigJson() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "name": "Invalid JSON",
                  "code": "invalid_json",
                  "type": "POSTGRES",
                  "configJson": "{\\"host\\":\\"localhost\\""
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_DATA_SOURCE_CONFIG"))
                .andExpect(jsonPath("$.message").value("Data source config must be valid JSON"))
                .andExpect(content().string(not(containsString("localhost"))));
    }

    @Test
    void createRejectsNonObjectConfigJsonWithObjectMessage() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "name": "Invalid Shape",
                  "code": "invalid_shape",
                  "type": "POSTGRES",
                  "configJson": "[]"
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_DATA_SOURCE_CONFIG"))
                .andExpect(jsonPath("$.message").value("Data source config must be a JSON object"));
    }

    @Test
    void createRejectsUnsafeCodeWithoutPersistenceErrorLeak() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {
                  "name": "Unsafe Code",
                  "code": "drp_\\nerp",
                  "type": "POSTGRES",
                  "configJson": "{\\"host\\":\\"localhost\\"}"
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("数据源编码只能以小写字母开头，且只能包含小写字母、数字、下划线或中划线"))
                .andExpect(content().string(not(containsString("audit_event"))))
                .andExpect(content().string(not(containsString("payload_json"))))
                .andExpect(content().string(not(containsString("localhost"))))
                .andExpect(content().string(not(containsString("code must match"))))
                .andExpect(content().string(not(containsString("正则"))))
                .andExpect(content().string(not(containsString("^[a-z]"))));
    }

    @Test
    void updateRejectsBlankName() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "to_update");
        String patchBody = """
                {
                  "name": "   "
                }
                """;

        mockMvc.perform(patch("/api/v1/projects/{projectId}/data-sources/{sourceId}", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(patchBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_DATA_SOURCE_NAME"));
    }

    @Test
    void testConnectionReturnsNotFoundForUnknownSource() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/test-connection",
                        DRP_PROJECT_ID,
                        "99999999-0000-0000-0000-000000000999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("DATA_SOURCE_NOT_FOUND"));
    }

    @Test
    void failedConnectionTestIsSanitizedAndAudited() throws Exception {
        var adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String sourceId = createDataSourceId(adminToken, "failed_connection");
        when(integrationAdapter.testConnection(any(DataSourceConfig.class)))
                .thenThrow(new IllegalStateException("password=top-secret host=10.0.0.1"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources/{sourceId}/test-connection", DRP_PROJECT_ID, sourceId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.message").value("Connection test failed"))
                .andExpect(content().string(not(containsString("top-secret"))))
                .andExpect(content().string(not(containsString("10.0.0.1"))));

        Integer auditCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE project_id = ?
                  AND resource_id = ?
                  AND event_type = 'DATA_SOURCE_CONNECTION_TESTED'
                  AND CAST(payload_json AS VARCHAR) LIKE '%false%'
                """, Integer.class, DRP_PROJECT_ID, sourceId);
        assertThat(auditCount).isEqualTo(1);
    }

    private org.springframework.test.web.servlet.ResultActions createDataSource(jakarta.servlet.http.Cookie token, String code) throws Exception {
        String body = """
                {
                  "name": "DRP ERP",
                  "code": "%s",
                  "type": "POSTGRES",
                  "configJson": "{\\"host\\":\\"localhost\\",\\"database\\":\\"drp\\",\\"password\\":\\"top-secret\\"}"
                }
                """.formatted(code);

        return mockMvc.perform(post("/api/v1/projects/{projectId}/data-sources", DRP_PROJECT_ID)
                .with(csrf())
                .cookie(token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String createDataSourceId(jakarta.servlet.http.Cookie token, String code) throws Exception {
        String response = createDataSource(token, code)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private void assertAuditEvent(String sourceId, String eventType) {
        Integer auditCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM audit_event
                WHERE project_id = ?
                  AND resource_id = ?
                  AND event_type = ?
                """, Integer.class, DRP_PROJECT_ID, sourceId, eventType);
        assertThat(auditCount).isEqualTo(1);
    }
}
