package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.ModelingAgentRunner;
import com.mgdaas.whartonto.ai.agent.ModelingTurnEvent;
import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.model.AiChatMessage;
import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.service.AiConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import reactor.core.publisher.Flux;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class VibeModelingStreamControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AiConversationService conversationService;

    @MockBean
    private ModelingAgentRunner modelingAgentRunner;

    @Test
    void streamsDeltasToolResultsAndCompletionAsServerSentEvents() throws Exception {
        AuthenticatedHttpClient auth = authenticatedClient();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-stream", auth);

        ModelingToolContext toolContext = new ModelingToolContext(AiModelingContext.empty());
        new ObjectTypeTools(toolContext).createObjectType("客户", "ai_customer", null);
        when(modelingAgentRunner.streamTurn(any())).thenReturn(Flux.just(
                ModelingTurnEvent.assistantDelta("正在创建"),
                ModelingTurnEvent.toolResult(toolContext.events().getFirst()),
                ModelingTurnEvent.completed(new TurnResult("已创建客户对象。", toolContext.events(), List.of(), Map.of()))
        ));

        HttpResponse<java.util.stream.Stream<String>> response = auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ai/modeling/agent-turn/stream"
                                .formatted(port, PROJECT_ID)))
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(agentTurnBody(branchId, modelId)))
                        .build(),
                HttpResponse.BodyHandlers.ofLines()
        );

        assertThat(response.statusCode()).isEqualTo(200);
        String body = response.body().collect(Collectors.joining("\n"));
        assertThat(body).contains("event:assistant_delta").contains("正在创建");
        assertThat(body).contains("event:tool_result").contains("ai_customer");
        assertThat(body).contains("event:turn_completed").contains("已创建客户对象。").contains("runId");

        Integer auditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'AI_MODELING_AGENT_TURN'", Integer.class);
        assertThat(auditCount).isGreaterThanOrEqualTo(1);
    }

    @Test
    void persistsAndStreamsPartialTurnWhenModelingEndsWithError() throws Exception {
        AuthenticatedHttpClient auth = authenticatedClient();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-stream-error", auth);
        TurnResult partial = new TurnResult(
                "已经完成部分建模。",
                List.of(),
                List.of(),
                Map.of(),
                List.of(
                        AiMessageSegment.text("已经完成部分建模。"),
                        AiMessageSegment.error("AI_MODEL_CALL_FAILED", "Insufficient Balance")
                )
        );
        when(modelingAgentRunner.streamTurn(any())).thenReturn(Flux.just(
                ModelingTurnEvent.assistantDelta("已经完成部分建模。"),
                ModelingTurnEvent.error("AI_MODEL_CALL_FAILED", "Insufficient Balance", partial)
        ));

        HttpResponse<String> response = postAgentTurn(auth, agentTurnBody(branchId, modelId));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains(
                        "event:error",
                        "\"conversationId\":",
                        "\"assistantMessage\":\"已经完成部分建模。\"",
                        "\"errorCode\":\"AI_MODEL_CALL_FAILED\"",
                        "\"message\":\"Insufficient Balance\""
                )
                .doesNotContain("responseBody", "unknown_error", "invalid_request_error");
        UUID conversationId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_conversation WHERE branch_id = ?::uuid",
                UUID.class,
                branchId
        );
        List<Map<String, Object>> messages = jdbcTemplate.queryForList(
                "SELECT role, content, segments_json FROM ai_message WHERE conversation_id = ? ORDER BY created_at",
                conversationId
        );
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0))
                .containsEntry("ROLE", "user")
                .containsEntry("CONTENT", "帮我更新客户模型");
        assertThat(messages.get(1))
                .containsEntry("ROLE", "assistant")
                .containsEntry("CONTENT", "已经完成部分建模。");
        assertThat(String.valueOf(messages.get(1).get("SEGMENTS_JSON")))
                .contains("AI_MODEL_CALL_FAILED", "Insufficient Balance");
        assertThat(conversationService.history(conversationId)).extracting(AiChatMessage::content)
                .containsExactly("帮我更新客户模型", "已经完成部分建模。");
    }

    @Test
    void persistsSubmittedMessageWhenModelingFailsBeforeAnyChunk() throws Exception {
        AuthenticatedHttpClient auth = authenticatedClient();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-stream-early-error", auth);
        when(modelingAgentRunner.streamTurn(any())).thenReturn(Flux.just(
                ModelingTurnEvent.error("AI_MODEL_CALL_FAILED", "Gateway unavailable")
        ));

        HttpResponse<String> response = postAgentTurn(auth, agentTurnBody(branchId, modelId));

        assertThat(response.statusCode()).isEqualTo(200);
        UUID conversationId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_conversation WHERE branch_id = ?::uuid",
                UUID.class,
                branchId
        );
        List<Map<String, Object>> messages = jdbcTemplate.queryForList(
                "SELECT role, content, segments_json FROM ai_message WHERE conversation_id = ? ORDER BY created_at",
                conversationId
        );
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0))
                .containsEntry("ROLE", "user")
                .containsEntry("CONTENT", "帮我更新客户模型");
        assertThat(messages.get(1))
                .containsEntry("ROLE", "assistant")
                .containsEntry("CONTENT", "");
        assertThat(String.valueOf(messages.get(1).get("SEGMENTS_JSON")))
                .contains("AI_MODEL_CALL_FAILED", "Gateway unavailable");
    }

    @Test
    void closedBranchIsRejectedBeforeStreamStarts() throws Exception {
        AuthenticatedHttpClient auth = authenticatedClient();
        String modelId = createEnabledProviderModel();
        String branchId = createBranch("feature/ai-stream-closed", auth);
        jdbcTemplate.update("UPDATE ontology_branch SET status = 'SUBMITTED' WHERE id = ?::uuid", branchId);

        HttpResponse<String> response = auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ai/modeling/agent-turn/stream"
                                .formatted(port, PROJECT_ID)))
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(agentTurnBody(branchId, modelId)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("ONTOLOGY_BRANCH_NOT_OPEN");
    }

    private AuthenticatedHttpClient authenticatedClient() throws Exception {
        URI baseUri = URI.create("http://127.0.0.1:%d".formatted(port));
        CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookieManager).build();
        client.send(
                HttpRequest.newBuilder()
                        .uri(baseUri.resolve("/api/v1/auth/config"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.discarding()
        );
        String csrfCookieValue = cookieManager.getCookieStore().get(baseUri).stream()
                .filter(cookie -> "XSRF-TOKEN".equals(cookie.getName()))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElseThrow();
        String csrfToken = URLDecoder.decode(csrfCookieValue, StandardCharsets.UTF_8);
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder()
                        .uri(baseUri.resolve("/api/v1/auth/session"))
                        .header("Content-Type", "application/json")
                        .header("X-XSRF-TOKEN", csrfToken)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"admin\",\"password\":\"admin\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(cookieManager.getCookieStore().get(baseUri)).anyMatch(
                cookie -> "WHARTONTO_SESSION".equals(cookie.getName()));
        return new AuthenticatedHttpClient(client, cookieManager, baseUri, csrfCookieValue, csrfToken);
    }

    private String createBranch(String name, AuthenticatedHttpClient auth) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"description\":\"AI modeling stream test branch\"}";
        HttpResponse<String> response = auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ontology/branches"
                                .formatted(port, PROJECT_ID)))
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body().replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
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

    private String agentTurnBody(String branchId, String modelId) {
        return """
                {
                  "branchId":"%s",
                  "modelId":"%s",
                  "message":"帮我更新客户模型",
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

    private HttpResponse<String> postAgentTurn(AuthenticatedHttpClient auth, String body) throws Exception {
        return auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ai/modeling/agent-turn/stream"
                                .formatted(port, PROJECT_ID)))
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private record AuthenticatedHttpClient(
            HttpClient client,
            CookieManager cookieManager,
            URI baseUri,
            String csrfCookieValue,
            String csrfHeaderValue
    ) {
        String csrfToken() {
            boolean present = cookieManager.getCookieStore().get(baseUri).stream()
                    .anyMatch(cookie -> "XSRF-TOKEN".equals(cookie.getName()));
            if (!present) {
                HttpCookie cookie = new HttpCookie("XSRF-TOKEN", csrfCookieValue);
                cookie.setPath("/");
                cookieManager.getCookieStore().add(baseUri, cookie);
            }
            return csrfHeaderValue;
        }
    }
}
