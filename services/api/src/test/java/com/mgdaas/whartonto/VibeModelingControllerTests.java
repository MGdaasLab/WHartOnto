package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.ModelingAgentRunner;
import com.mgdaas.whartonto.ai.agent.TurnCommand;
import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.PropertyTools;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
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
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VibeModelingControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private ModelingAgentRunner modelingAgentRunner;

    @Test
    void agentTurnAppliesModelToolEventsToWorkingDiff() throws Exception {
        EnabledProviderModels models = createEnabledProviderModels();
        String branchId = createBranch("feature/ai-agent-turn");
        ModelingToolContext toolContext = new ModelingToolContext(AiModelingContext.empty());
        new ObjectTypeTools(toolContext).createObjectType("客户", "ai_customer", null);
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "已创建客户对象。", toolContext.events(), List.of(), Map.of("totalTokens", 15)));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, models.selectedModelId(), List.of(), List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runId").exists())
                .andExpect(jsonPath("$.data.assistantMessage").value("已创建客户对象。"))
                .andExpect(jsonPath("$.data.toolEvents[0].toolCallId").value("create_object_type"))
                .andExpect(jsonPath("$.data.toolEvents[0].type").value("object.create"))
                .andExpect(jsonPath("$.data.toolEvents[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.data.toolEvents[0].change.after.code").value("ai_customer"))
                .andExpect(jsonPath("$.data.warnings.length()").value(0));

        org.mockito.ArgumentCaptor<TurnCommand> commandCaptor = org.mockito.ArgumentCaptor.forClass(TurnCommand.class);
        verify(modelingAgentRunner).runTurn(commandCaptor.capture());
        assertThat(commandCaptor.getValue().config().providerId().toString()).isEqualTo(models.providerId());
        assertThat(commandCaptor.getValue().config().modelId().toString()).isEqualTo(models.selectedModelId());
        assertThat(commandCaptor.getValue().config().provider()).isEqualTo("deepseek");
        assertThat(commandCaptor.getValue().config().model()).isEqualTo("deepseek-reasoner");

        mockMvc.perform(get("/api/v1/projects/{projectId}/audit-events", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].eventType", hasItems("AI_MODELING_AGENT_TURN")));

        String payloadJson = jdbcTemplate.queryForObject("""
                SELECT payload_json
                FROM audit_event
                WHERE event_type = 'AI_MODELING_AGENT_TURN'
                ORDER BY created_at DESC
                LIMIT 1
                """, String.class);
        assertThat(payloadJson).contains(models.providerId());
        assertThat(payloadJson).contains(models.selectedModelId());
    }

    @Test
    void agentTurnUsesBatchApplyForSameTurnCreateObjectThenProperty() throws Exception {
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-batch-tool-chain");
        ModelingToolContext toolContext = new ModelingToolContext(AiModelingContext.empty());
        new ObjectTypeTools(toolContext).createObjectType("客户批量", "ai_batch_customer", null);
        new PropertyTools(toolContext).addProperty("客户批量", "客户姓名", "customer_name", "STRING", true, null, null, null, null);
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "已创建客户批量对象和客户姓名属性。", toolContext.events(), List.of(), Map.of()));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.toolEvents.length()").value(2))
                .andExpect(jsonPath("$.data.toolEvents[0].status").value("APPLIED"))
                .andExpect(jsonPath("$.data.toolEvents[1].status").value("APPLIED"))
                .andExpect(jsonPath("$.data.toolEvents[1].type").value("property.create"))
                .andExpect(jsonPath("$.data.toolEvents[1].change.after.objectTypeId").value(org.hamcrest.Matchers.not("")))
                .andExpect(jsonPath("$.data.toolEvents[1].change.after.dataType").value("string"));
    }

    @Test
    void rejectsDisabledSelectedModel() throws Exception {
        String modelId = createEnabledProviderModel();
        jdbcTemplate.update("UPDATE ai_provider_model SET enabled = false WHERE id = ?::uuid", modelId);
        String branchId = createBranch("feature/disabled-model");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_MODEL_NOT_CONFIGURED"));
    }

    @Test
    void validatesBranchBeforeResolvingSelectedModel() throws Exception {
        String branchId = createBranch("feature/closed-branch");
        jdbcTemplate.update("UPDATE ontology_branch SET status = 'SUBMITTED' WHERE id = ?::uuid", branchId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, UUID.randomUUID().toString(), List.of(), List.of())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_BRANCH_NOT_OPEN"));
    }

    @Test
    void agentTurnWithoutConversationAndMessagesCreatesConversation() throws Exception {
        clearAiConversations();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-conversation-create");
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "好的。", List.of(), List.of(), Map.of()));

        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        Integer messageCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_message", Integer.class);
        assertThat(messageCount).isEqualTo(2);
        assertThat(response).contains("conversationId");
    }

    @Test
    void agentTurnWithConversationIdLoadsHistoryFromDatabase() throws Exception {
        clearAiConversations();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-conversation-continue");
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "第一轮完成。", List.of(), List.of(), Map.of()));

        String first = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String conversationId = first.replaceFirst("(?s).*\"conversationId\":\"([^\"]+)\".*", "$1");

        org.mockito.ArgumentCaptor<TurnCommand> captor = org.mockito.ArgumentCaptor.forClass(TurnCommand.class);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBodyWithConversation(branchId, modelId, conversationId)))
                .andExpect(status().isOk());

        verify(modelingAgentRunner, org.mockito.Mockito.times(2)).runTurn(captor.capture());
        assertThat(captor.getAllValues().get(1).history()).hasSize(2);
        assertThat(captor.getAllValues().get(1).history().get(1).content()).isEqualTo("第一轮完成。");
    }

    @Test
    void deletedConversationCannotContinueBeforeModelRunnerInvocation() throws Exception {
        clearAiConversations();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-conversation-deleted");
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "First turn.", List.of(), List.of(), Map.of()));

        String first = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String conversationId = first.replaceFirst("(?s).*\"conversationId\":\"([^\"]+)\".*", "$1");
        jdbcTemplate.update("UPDATE ai_conversation SET deleted_at = now() WHERE id = ?::uuid", conversationId);
        clearInvocations(modelingAgentRunner);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBodyWithConversation(branchId, modelId, conversationId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));

        verifyNoInteractions(modelingAgentRunner);
    }

    @Test
    void legacyStatelessPathStillWorksWithClientHistory() throws Exception {
        clearAiConversations();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-legacy-stateless");
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "ok", List.of(), List.of(), Map.of()));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBodyWithClientMessages(branchId, modelId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").doesNotExist());

        Integer conversationCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_conversation", Integer.class);
        assertThat(conversationCount).isZero();
    }

    @Test
    void latestConversationEndpointReturnsSnapshot() throws Exception {
        clearAiConversations();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-conversation-latest");
        ModelingToolContext toolContext = new ModelingToolContext(AiModelingContext.empty());
        new ObjectTypeTools(toolContext).createObjectType("客户", "ai_customer", null);
        when(modelingAgentRunner.runTurn(any(TurnCommand.class))).thenReturn(new TurnResult(
                "已创建客户。", toolContext.events(), List.of(), Map.of()));

        String first = mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId, List.of(), List.of())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String conversationId = first.replaceFirst("(?s).*\"conversationId\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ai/modeling/conversations/latest", PROJECT_ID)
                        .param("branchId", branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").value(conversationId))
                .andExpect(jsonPath("$.data.messages.length()").value(2))
                .andExpect(jsonPath("$.data.messages[1].toolEvents[0].type").value("object.create"));
    }

    private String createBranch(String name) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"description\":\"AI modeling test branch\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createEnabledProviderModel() {
        jdbcTemplate.update("DELETE FROM ai_provider_model");
        jdbcTemplate.update("DELETE FROM ai_provider_config");
        UUID providerId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, updated_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                providerId,
                UUID.fromString(PROJECT_ID),
                "DeepSeek",
                "deepseek",
                true,
                "https://models.example.test/v1",
                "test-key",
                60,
                true,
                UUID.fromString("00000000-0000-0000-0000-000000000001"));
        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                modelId,
                UUID.fromString(PROJECT_ID),
                providerId,
                "DeepSeek Chat",
                "deepseek-chat",
                true,
                true,
                10);
        return modelId.toString();
    }

    private EnabledProviderModels createEnabledProviderModels() {
        jdbcTemplate.update("DELETE FROM ai_provider_model");
        jdbcTemplate.update("DELETE FROM ai_provider_config");
        UUID providerId = UUID.randomUUID();
        UUID defaultModelId = UUID.randomUUID();
        UUID selectedModelId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, updated_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                providerId,
                UUID.fromString(PROJECT_ID),
                "DeepSeek",
                "deepseek",
                true,
                "https://models.example.test/v1",
                "test-key",
                60,
                true,
                UUID.fromString("00000000-0000-0000-0000-000000000001"));
        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                defaultModelId,
                UUID.fromString(PROJECT_ID),
                providerId,
                "DeepSeek Chat",
                "deepseek-chat",
                true,
                true,
                10);
        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                selectedModelId,
                UUID.fromString(PROJECT_ID),
                providerId,
                "DeepSeek Reasoner",
                "deepseek-reasoner",
                true,
                false,
                20);
        return new EnabledProviderModels(providerId.toString(), selectedModelId.toString());
    }

    private String agentTurnBody(String branchId, String modelId, List<Map<String, Object>> objectTypes, List<Map<String, Object>> workingChanges) {
        return """
                {
                  "branchId":"%s",
                  "modelId":"%s",
                  "message":"帮我更新客户模型",
                  "messages":[],
                  "autoCreateNodes":true,
                  "context":{
                    "projectId":"%s",
                    "objectTypes":%s,
                    "properties":[],
                    "linkTypes":[],
                    "workingChanges":%s
                  }
                }
                """.formatted(branchId, modelId, PROJECT_ID, jsonArray(objectTypes), jsonArray(workingChanges));
    }

    private String agentTurnBodyWithConversation(String branchId, String modelId, String conversationId) {
        return agentTurnBody(branchId, modelId, List.of(), List.of())
                .replaceFirst("\\{", "{\"conversationId\":\"" + conversationId + "\",");
    }

    private String agentTurnBodyWithClientMessages(String branchId, String modelId) {
        return agentTurnBody(branchId, modelId, List.of(), List.of())
                .replace("\"messages\":[]",
                        "\"messages\":[{\"role\":\"user\",\"content\":\"上一轮\"},{\"role\":\"assistant\",\"content\":\"好的\"}]");
    }

    private void clearAiConversations() {
        jdbcTemplate.update("DELETE FROM ai_message");
        jdbcTemplate.update("DELETE FROM ai_conversation");
    }

    private String jsonArray(List<Map<String, Object>> values) {
        if (values == null || values.isEmpty()) {
            return "[]";
        }
        throw new IllegalArgumentException("Test helper only supports empty arrays");
    }

    private record EnabledProviderModels(String providerId, String selectedModelId) {
    }
}

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VibeModelingDisabledControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private ModelingAgentRunner modelingAgentRunner;

    @Test
    void rejectsAgentTurnWhenSelectedModelIsDisabled() throws Exception {
        String branchId = createBranch("feature/disabled-selected-model");
        String modelId = createDisabledProviderModel();

        mockMvc.perform(post("/api/v1/projects/{projectId}/ai/modeling/agent-turn", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentTurnBody(branchId, modelId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_MODEL_NOT_CONFIGURED"));
    }

    private String createBranch(String name) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"description\":\"AI modeling test branch\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createDisabledProviderModel() {
        jdbcTemplate.update("DELETE FROM ai_provider_model");
        jdbcTemplate.update("DELETE FROM ai_provider_config");
        UUID providerId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, updated_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                providerId,
                UUID.fromString(PROJECT_ID),
                "DeepSeek",
                "deepseek",
                true,
                "https://models.example.test/v1",
                "test-key",
                60,
                true,
                UUID.fromString("00000000-0000-0000-0000-000000000001"));
        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                modelId,
                UUID.fromString(PROJECT_ID),
                providerId,
                "DeepSeek Chat",
                "deepseek-chat",
                false,
                true,
                10);
        return modelId.toString();
    }

    private String agentTurnBody(String branchId, String modelId) {
        return """
                {
                  "branchId":"%s",
                  "modelId":"%s",
                  "message":"帮我更新模型",
                  "messages":[],
                  "autoCreateNodes":true,
                  "context":{
                    "projectId":"%s",
                    "objectTypes":[],
                    "properties":[],
                    "linkTypes":[],
                    "workingChanges":[]
                  }
                }
                """.formatted(branchId, modelId, PROJECT_ID);
    }
}
