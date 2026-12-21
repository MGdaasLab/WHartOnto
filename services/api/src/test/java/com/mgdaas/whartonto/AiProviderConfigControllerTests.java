package com.mgdaas.whartonto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiProviderConfigControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetAiProviders() {
        jdbcTemplate.update("DELETE FROM audit_event WHERE event_type LIKE 'AI_PROVIDER_%'");
        jdbcTemplate.update("DELETE FROM ai_provider_model");
        jdbcTemplate.update("DELETE FROM ai_provider_config");
    }

    @Test
    void projectAdminCanCreateProviderWithMultipleModelsWithoutEchoingApiKey() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "DeepSeek",
                                  "providerType": "deepseek",
                                  "enabled": true,
                                  "baseUrl": "https://api.deepseek.example/v1",
                                  "apiKey": "sk-deepseek-secret",
                                  "timeoutSeconds": 45,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "DeepSeek Chat",
                                      "modelName": "deepseek-chat",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    },
                                    {
                                      "displayName": "DeepSeek Reasoner",
                                      "modelName": "deepseek-reasoner",
                                      "enabled": true,
                                      "defaultModel": false,
                                      "sortOrder": 20
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("DeepSeek"))
                .andExpect(jsonPath("$.data.providerType").value("deepseek"))
                .andExpect(jsonPath("$.data.defaultProvider").value(true))
                .andExpect(jsonPath("$.data.apiKeyConfigured").value(true))
                .andExpect(jsonPath("$.data.maskedApiKey").value("sk-d****cret"))
                .andExpect(jsonPath("$.data.apiKey").doesNotExist())
                .andExpect(jsonPath("$.data.models.length()").value(2))
                .andExpect(jsonPath("$.data.models[0].modelName").value("deepseek-chat"))
                .andExpect(jsonPath("$.data.models[0].defaultModel").value(true));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providers.length()").value(1))
                .andExpect(jsonPath("$.data.defaultProviderId").isNotEmpty())
                .andExpect(jsonPath("$.data.defaultModelId").isNotEmpty())
                .andExpect(jsonPath("$.data.providers[0].models.length()").value(2))
                .andExpect(jsonPath("$.data.providers[0].apiKey").doesNotExist());

        String payloadJson = jdbcTemplate.queryForObject("""
                SELECT payload_json
                FROM audit_event
                WHERE event_type = 'AI_PROVIDER_CREATED'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class);
        assertThat(payloadJson)
                .contains("DeepSeek")
                .contains("deepseek-chat")
                .doesNotContain("sk-deepseek-secret");
    }

    @Test
    void updatePreservesExistingSecretWhenApiKeyIsOmittedAndCanClearItExplicitly() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        String providerId = createProvider(adminToken);

        mockMvc.perform(put("/api/v1/projects/{projectId}/ai/providers/{providerId}", PROJECT_ID, providerId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "DeepSeek Updated",
                                  "providerType": "deepseek",
                                  "enabled": true,
                                  "baseUrl": "https://api.deepseek.example/v1",
                                  "timeoutSeconds": 30,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "DeepSeek Chat",
                                      "modelName": "deepseek-chat",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("DeepSeek Updated"))
                .andExpect(jsonPath("$.data.apiKeyConfigured").value(true));

        mockMvc.perform(put("/api/v1/projects/{projectId}/ai/providers/{providerId}", PROJECT_ID, providerId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "DeepSeek Updated",
                                  "providerType": "deepseek",
                                  "enabled": false,
                                  "baseUrl": "https://api.deepseek.example/v1",
                                  "clearApiKey": true,
                                  "timeoutSeconds": 30,
                                  "defaultProvider": false,
                                  "models": []
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.apiKeyConfigured").value(false));
    }

    @Test
    void updatingProviderCanRemoveModelAndRenameRetainedModelWithoutTransientUniqueConflict() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        String providerId = createProviderWithTwoModels(adminToken);
        UUID retainedModelId = jdbcTemplate.queryForObject("""
                SELECT id
                FROM ai_provider_model
                WHERE provider_id = ?
                  AND model_name = ?
                """, UUID.class, UUID.fromString(providerId), "model-a");

        mockMvc.perform(put("/api/v1/projects/{projectId}/ai/providers/{providerId}", PROJECT_ID, providerId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Rename Provider",
                                  "providerType": "openai-compatible",
                                  "enabled": true,
                                  "baseUrl": "https://api.rename.example/v1",
                                  "apiKey": "sk-rename-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "id": "%s",
                                      "displayName": "Model A Renamed",
                                      "modelName": "model-b",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """.formatted(retainedModelId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.models.length()").value(1))
                .andExpect(jsonPath("$.data.models[0].id").value(retainedModelId.toString()))
                .andExpect(jsonPath("$.data.models[0].modelName").value("model-b"));
    }

    @Test
    void rejectsEnabledProviderWithoutEnabledModel() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Broken",
                                  "providerType": "openai",
                                  "enabled": true,
                                  "baseUrl": "https://api.openai.example/v1",
                                  "apiKey": "sk-test-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": true,
                                  "models": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_PROVIDER_CONFIG_INVALID"));
    }

    @Test
    void rejectsDuplicateProviderNameWithControlledBadRequest() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        createProvider(adminToken);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "DeepSeek",
                                  "providerType": "openai-compatible",
                                  "enabled": true,
                                  "baseUrl": "https://api.duplicate.example/v1",
                                  "apiKey": "sk-duplicate-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": false,
                                  "models": [
                                    {
                                      "displayName": "Duplicate Model",
                                      "modelName": "duplicate-model",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_PROVIDER_CONFIG_INVALID"));
    }

    @Test
    void rejectsDuplicateModelNamesWithinOneProviderRequestWithControlledBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Duplicate Models",
                                  "providerType": "openai-compatible",
                                  "enabled": true,
                                  "baseUrl": "https://api.models.example/v1",
                                  "apiKey": "sk-models-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "Model One",
                                      "modelName": "shared-model",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    },
                                    {
                                      "displayName": "Model Two",
                                      "modelName": "shared-model",
                                      "enabled": true,
                                      "defaultModel": false,
                                      "sortOrder": 20
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_PROVIDER_CONFIG_INVALID"));
    }

    @Test
    void modelOptionsReturnEnabledModelsOnlyForOntologyEditors() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        createProvider(adminToken);
        var editorToken = TestAuth.session(mockMvc, "admin", "admin");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ai/model-options", PROJECT_ID)
                        .with(csrf())
                        .cookie(editorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.models.length()").value(1))
                .andExpect(jsonPath("$.data.models[0].providerName").value("DeepSeek"))
                .andExpect(jsonPath("$.data.models[0].modelName").value("deepseek-chat"))
                .andExpect(jsonPath("$.data.models[0].apiKey").doesNotExist());
    }

    @Test
    void analystCanReadButCannotManageProviders() throws Exception {
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.providers").isEmpty());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "No permission",
                                  "providerType": "openai-compatible",
                                  "enabled": false,
                                  "baseUrl": "",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": false,
                                  "models": []
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void deletingDefaultProviderPromotesNextEnabledProvider() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        String firstId = createProvider(adminToken);
        String secondId = createOllamaProvider(adminToken);

        mockMvc.perform(delete("/api/v1/projects/{projectId}/ai/providers/{providerId}", PROJECT_ID, firstId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultProviderId").value(secondId))
                .andExpect(jsonPath("$.data.providers[0].defaultProvider").value(true));
    }

    @Test
    void creatingNewDefaultProviderDemotesExistingDefaultWithoutViolatingUniqueConstraint() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);
        String firstId = createProvider(adminToken);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "OpenAI",
                                  "providerType": "openai",
                                  "enabled": true,
                                  "baseUrl": "https://api.openai.example/v1",
                                  "apiKey": "sk-openai-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "GPT-4.1",
                                      "modelName": "gpt-4.1",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("OpenAI"))
                .andExpect(jsonPath("$.data.defaultProvider").value(true));

        Integer defaultCount = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM ai_provider_config
                WHERE project_id = ?
                  AND is_default = true
                """, Integer.class, UUID.fromString(PROJECT_ID));
        Boolean originalStillDefault = jdbcTemplate.queryForObject("""
                SELECT is_default
                FROM ai_provider_config
                WHERE project_id = ?
                  AND id = ?
                """, Boolean.class, UUID.fromString(PROJECT_ID), UUID.fromString(firstId));

        assertThat(defaultCount).isEqualTo(1);
        assertThat(originalStillDefault).isFalse();
    }

    @Test
    void schemaRejectsDuplicateDefaultProvidersAndModels() {
        UUID firstProviderId = UUID.randomUUID();
        UUID secondProviderId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                firstProviderId, UUID.fromString(PROJECT_ID), "Default Provider 1", "openai", true,
                "https://api.one.example/v1", "sk-provider-one", 60, true);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                        INSERT INTO ai_provider_config (
                            id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """,
                        secondProviderId, UUID.fromString(PROJECT_ID), "Default Provider 2", "openai", true,
                        "https://api.two.example/v1", "sk-provider-two", 60, true))
                .isInstanceOf(DataAccessException.class);

        UUID firstModelId = UUID.randomUUID();
        UUID secondModelId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                firstModelId, UUID.fromString(PROJECT_ID), firstProviderId, "Default Model 1", "model-one", true, true, 10);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                        INSERT INTO ai_provider_model (
                            id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """,
                        secondModelId, UUID.fromString(PROJECT_ID), firstProviderId, "Default Model 2", "model-two", true, true, 20))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void schemaRejectsProviderModelProjectMismatch() {
        UUID providerId = UUID.randomUUID();
        UUID otherProjectId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO project (
                    id, code, name, description, status, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                otherProjectId, "P-MISMATCH", "Project Mismatch", "Mismatch project", "ACTIVE");

        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                providerId, UUID.fromString(PROJECT_ID), "Mismatch Provider", "openai-compatible", true,
                "https://api.provider.example/v1", "sk-provider-secret", 60, false);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                        INSERT INTO ai_provider_model (
                            id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        """,
                        UUID.randomUUID(), otherProjectId, providerId, "Mismatched Model", "mismatch-model", true, true, 10))
                .isInstanceOf(DataAccessException.class);
    }

    private String createProvider(jakarta.servlet.http.Cookie token) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "DeepSeek",
                                  "providerType": "deepseek",
                                  "enabled": true,
                                  "baseUrl": "https://api.deepseek.example/v1",
                                  "apiKey": "sk-deepseek-secret",
                                  "timeoutSeconds": 45,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "DeepSeek Chat",
                                      "modelName": "deepseek-chat",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createOllamaProvider(jakarta.servlet.http.Cookie token) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Ollama",
                                  "providerType": "ollama",
                                  "enabled": true,
                                  "baseUrl": "http://localhost:11434/v1",
                                  "timeoutSeconds": 90,
                                  "defaultProvider": false,
                                  "models": [
                                    {
                                      "displayName": "Qwen Local",
                                      "modelName": "qwen2.5",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createProviderWithTwoModels(jakarta.servlet.http.Cookie token) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/providers", PROJECT_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Rename Provider",
                                  "providerType": "openai-compatible",
                                  "enabled": true,
                                  "baseUrl": "https://api.rename.example/v1",
                                  "apiKey": "sk-rename-secret",
                                  "timeoutSeconds": 60,
                                  "defaultProvider": true,
                                  "models": [
                                    {
                                      "displayName": "Model A",
                                      "modelName": "model-a",
                                      "enabled": true,
                                      "defaultModel": true,
                                      "sortOrder": 10
                                    },
                                    {
                                      "displayName": "Model B",
                                      "modelName": "model-b",
                                      "enabled": true,
                                      "defaultModel": false,
                                      "sortOrder": 20
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }
}
