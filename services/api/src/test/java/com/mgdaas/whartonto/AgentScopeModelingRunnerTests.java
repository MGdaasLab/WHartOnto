package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.AgentModelFactory;
import com.mgdaas.whartonto.ai.agent.AgentScopeModelingRunner;
import com.mgdaas.whartonto.ai.agent.ModelingPrompts;
import com.mgdaas.whartonto.ai.agent.ModelingTurnEvent;
import com.mgdaas.whartonto.ai.agent.TurnCommand;
import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import com.mgdaas.whartonto.common.error.AppException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.CARDINALITY_PARAMETER_DESCRIPTION;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.DATA_TYPE_PARAMETER_DESCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentScopeModelingRunnerTests {
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void reActLoopFeedsToolFailureBackToModelAndAppliesCorrection() throws Exception {
        AtomicInteger count = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int index = count.incrementAndGet();
            String body = switch (index) {
                case 1 -> toolCall("call_1", "create_object_type", "{\"name\":\"Customer Copy\",\"code\":\"customer\"}");
                case 2 -> toolCall("call_2", "create_object_type", "{\"name\":\"Customer Archive\",\"code\":\"customer_archive\"}");
                default -> finalText("已创建客户归档对象。");
            };
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();

        AgentScopeModelingRunner runner = new AgentScopeModelingRunner(
                new AgentModelFactory(),
                new ModelingPrompts(new ObjectMapper()),
                Duration.ofSeconds(30)
        );
        AiModelingContext context = new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        );

        TurnResult result = runner.runTurn(new TurnCommand(
                UUID.randomUUID(),
                config("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", 30),
                "Create an archive customer object",
                List.of(),
                context
        ));

        assertThat(result.assistantMessage()).contains("客户归档");
        assertThat(result.toolEvents()).hasSize(2);
        assertThat(result.toolEvents()).extracting(event -> event.status())
                .containsExactly(AiToolStatus.FAILED, AiToolStatus.APPLIED);
        assertThat(result.toolEvents().get(0).errorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS");
        assertThat(result.toolEvents().get(1).change()).containsEntry("type", "object.create");
        assertThat(count.get()).isEqualTo(3);
    }

    @Test
    void nativeRunnerAllowsMoreThanEightToolIterations() throws Exception {
        AtomicInteger count = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int index = count.incrementAndGet();
            String body = index <= 9
                    ? toolCall("call_" + index, "create_object_type",
                    "{\"name\":\"Object " + index + "\",\"code\":\"object_" + index + "\"}")
                    : finalText("Created nine object types.");
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();

        TurnResult result = runner().runTurn(command(AiModelingContext.empty(), 30));

        assertThat(result.toolEvents()).hasSize(9);
        assertThat(result.toolEvents()).extracting(event -> event.status())
                .containsOnly(AiToolStatus.APPLIED);
        assertThat(result.assistantMessage()).isEqualTo("Created nine object types.");
        assertThat(count.get()).isEqualTo(10);
    }

    @Test
    void mapsTimeoutToAppException() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        AgentScopeModelingRunner runner = new AgentScopeModelingRunner(
                new AgentModelFactory(),
                new ModelingPrompts(new ObjectMapper()),
                Duration.ofMillis(50)
        );

        AppException exception = assertThrows(AppException.class, () -> runner.runTurn(new TurnCommand(
                UUID.randomUUID(),
                config("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", 1),
                "hi",
                List.of(),
                AiModelingContext.empty()
        )));

        assertThat(exception.getErrorCode()).isEqualTo("AI_MODEL_TIMEOUT");
    }

    @Test
    void privateProviderUsesStructuredOutputFallback() throws Exception {
        AtomicInteger count = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            count.incrementAndGet();
            String body = structuredOutput("""
                    {"toolCalls":[{"name":"create_object_type","arguments":{"name":"Customer","code":"customer"}}]}
                    """);
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();

        TurnResult result = new AgentScopeModelingRunner(
                new AgentModelFactory(),
                new ModelingPrompts(new ObjectMapper()),
                Duration.ofSeconds(30)
        ).runTurn(new TurnCommand(
                UUID.randomUUID(),
                new ResolvedModelGatewayConfig(
                        true,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "private",
                        "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                        null,
                        "local-model",
                        30,
                        true
                ),
                "Create customer object",
                List.of(),
                AiModelingContext.empty()
        ));

        assertThat(result.toolEvents()).hasSize(1);
        assertThat(result.toolEvents().getFirst().status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(result.toolEvents().getFirst().type()).isEqualTo("object.create");
        assertThat(count.get()).isEqualTo(1);
    }

    @Test
    void nativeRequestContainsSharedToolParameterDescriptions() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] payload = finalText("No changes needed.").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();

        runner().runTurn(command(AiModelingContext.empty(), 30));

        JsonNode request = new ObjectMapper().readTree(requestBody.get());
        assertThat(toolParameterDescription(request, "add_property", "dataType"))
                .isEqualTo(DATA_TYPE_PARAMETER_DESCRIPTION);
        assertThat(toolParameterDescription(request, "update_property", "dataType"))
                .isEqualTo(DATA_TYPE_PARAMETER_DESCRIPTION);
        assertThat(toolParameterDescription(request, "create_link_type", "cardinality"))
                .isEqualTo(CARDINALITY_PARAMETER_DESCRIPTION);
        assertThat(toolParameterDescription(request, "update_link_type", "cardinality"))
                .isEqualTo(CARDINALITY_PARAMETER_DESCRIPTION);
        assertThat(toolParameters(request, "create_object_type").path("properties").has("icon")).isFalse();
        assertThat(toolParameters(request, "update_object_type").path("properties").has("icon")).isFalse();

        JsonNode createObjectParameters = toolParameters(request, "create_object_type");
        JsonNode updateObjectParameters = toolParameters(request, "update_object_type");
        assertThat(createObjectParameters.path("properties").has("primaryKeyProperty")).isFalse();
        assertThat(updateObjectParameters.path("properties").has("primaryKeyProperty")).isFalse();

        JsonNode addPropertyParameters = toolParameters(request, "add_property");
        assertThat(addPropertyParameters.path("properties").path("primaryKey").path("type").asText())
                .isEqualTo("boolean");
        assertThat(requiredParameters(addPropertyParameters)).doesNotContain("primaryKey");

        JsonNode setPrimaryKeyParameters = toolParameters(request, "set_primary_key");
        assertThat(setPrimaryKeyParameters.path("properties").fieldNames())
                .toIterable()
                .contains("object", "property");
        assertThat(requiredParameters(setPrimaryKeyParameters))
                .containsExactlyInAnyOrder("object", "property");

        JsonNode clearPrimaryKeyParameters = toolParameters(request, "clear_primary_key");
        assertThat(clearPrimaryKeyParameters.path("properties").fieldNames())
                .toIterable()
                .contains("object");
        assertThat(requiredParameters(clearPrimaryKeyParameters)).containsExactly("object");
    }

    @Test
    void streamTurnEmitsDeltasToolResultsAndCompletion() throws Exception {
        startStreamingScriptedServer(List.of(
                streamingToolCallChunks("create_object_type", "{\\\"name\\\":\\\"Customer\\\",\\\"code\\\":\\\"customer\\\"}"),
                streamingTextChunks("Created ", "customer object.")
        ));

        List<ModelingTurnEvent> events = runner()
                .streamTurn(command(AiModelingContext.empty(), 30))
                .collectList()
                .block(Duration.ofSeconds(30));

        assertThat(events).isNotNull();
        List<String> types = events.stream().map(ModelingTurnEvent::type).toList();
        assertThat(types).contains("tool_call", "tool_result", "assistant_delta");
        assertThat(types.getLast()).isEqualTo("turn_completed");
        String joined = events.stream()
                .filter(event -> "assistant_delta".equals(event.type()))
                .map(ModelingTurnEvent::delta)
                .reduce("", String::concat);
        assertThat(joined).isEqualTo("Created customer object.");
        assertThat(events.getLast().result().assistantMessage()).isEqualTo("Created customer object.");
        assertThat(events.getLast().result().toolEvents()).hasSize(1);
    }

    @Test
    void streamTurnMapsFailureToErrorEvent() throws Exception {
        startErrorServer(402, """
                {"error":{"message":"Insufficient Balance","type":"unknown_error","code":"invalid_request_error"}}
                """);

        List<ModelingTurnEvent> events = runner()
                .streamTurn(command(AiModelingContext.empty(), 5))
                .collectList()
                .block(Duration.ofSeconds(30));

        assertThat(events).isNotNull();
        assertThat(events.getLast().type()).isEqualTo("error");
        assertThat(events.getLast().errorCode()).isEqualTo("AI_MODEL_CALL_FAILED");
        assertThat(events.getLast().message()).isEqualTo("Insufficient Balance");
    }

    @Test
    void streamTurnMapsPreStreamFailureToErrorEventWithEmptyPartialResult() {
        ResolvedModelGatewayConfig missingCredentials = new ResolvedModelGatewayConfig(
                true,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "openai-compatible",
                "http://127.0.0.1:1/v1",
                null,
                "gpt-test",
                30,
                true
        );

        List<ModelingTurnEvent> events = runner()
                .streamTurn(new TurnCommand(
                        UUID.randomUUID(),
                        missingCredentials,
                        "Create customer object",
                        List.of(),
                        AiModelingContext.empty()
                ))
                .collectList()
                .block(Duration.ofSeconds(30));

        assertThat(events).isNotNull();
        ModelingTurnEvent error = events.getLast();
        assertThat(error.type()).isEqualTo("error");
        assertThat(error.errorCode()).isEqualTo("AI_MODEL_NOT_CONFIGURED");
        assertThat(error.result()).isNotNull();
        assertThat(error.result().assistantMessage()).isEmpty();
        assertThat(error.result().toolEvents()).isEmpty();
        assertThat(error.result().segments()).extracting(AiMessageSegment::type)
                .containsExactly("error");
    }

    @Test
    void streamTurnIncludesPartialResultWhenFailureFollowsText() throws Exception {
        startPartialThenStallServer("Partial response.");
        AgentScopeModelingRunner streamingRunner = new AgentScopeModelingRunner(
                new AgentModelFactory(),
                new ModelingPrompts(new ObjectMapper()),
                Duration.ofMillis(500)
        );

        List<ModelingTurnEvent> events = streamingRunner
                .streamTurn(command(AiModelingContext.empty(), 30))
                .collectList()
                .block(Duration.ofSeconds(30));

        assertThat(events).isNotNull();
        assertThat(events).extracting(ModelingTurnEvent::type)
                .contains("assistant_delta")
                .endsWith("error");
        ModelingTurnEvent error = events.getLast();
        assertThat(error.result()).isNotNull();
        assertThat(error.result().assistantMessage()).isEqualTo("Partial response.");
        assertThat(error.result().segments()).extracting(AiMessageSegment::type)
                .containsExactly("text", "error");
    }

    private AgentScopeModelingRunner runner() {
        return new AgentScopeModelingRunner(
                new AgentModelFactory(),
                new ModelingPrompts(new ObjectMapper()),
                Duration.ofSeconds(30)
        );
    }

    private TurnCommand command(AiModelingContext context, int timeoutSeconds) {
        return new TurnCommand(
                UUID.randomUUID(),
                config("http://127.0.0.1:" + server.getAddress().getPort() + "/v1", timeoutSeconds),
                "Create customer object",
                List.of(),
                context
        );
    }

    private void startStreamingScriptedServer(List<String> sseBodies) throws IOException {
        AtomicInteger index = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int i = Math.min(index.getAndIncrement(), sseBodies.size() - 1);
            byte[] payload = sseBodies.get(i).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
    }

    private void startErrorServer(int status, String responseBody) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] payload = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
    }

    private ResolvedModelGatewayConfig config(String baseUrl, int timeoutSeconds) {
        return new ResolvedModelGatewayConfig(
                true,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "openai-compatible",
                baseUrl,
                "test-key",
                "gpt-test",
                timeoutSeconds,
                true
        );
    }

    private String toolParameterDescription(JsonNode request, String toolName, String parameterName) {
        return toolParameters(request, toolName)
                .path("properties")
                .path(parameterName)
                .path("description")
                .asText();
    }

    private JsonNode toolParameters(JsonNode request, String toolName) {
        for (JsonNode tool : request.path("tools")) {
            JsonNode function = tool.path("function");
            if (toolName.equals(function.path("name").asText())) {
                return function.path("parameters");
            }
        }
        return new ObjectMapper().createObjectNode();
    }

    private List<String> requiredParameters(JsonNode parameters) {
        List<String> required = new java.util.ArrayList<>();
        parameters.path("required").forEach(value -> required.add(value.asText()));
        return required;
    }

    private String toolCall(String id, String name, String arguments) {
        return """
                {"id":"cmpl","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
                "message":{"role":"assistant","content":null,"tool_calls":[{"id":"%s","type":"function",
                "function":{"name":"%s","arguments":"%s"}}]},
                "finish_reason":"tool_calls"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """.formatted(id, name, arguments.replace("\"", "\\\""));
    }

    private String finalText(String text) {
        return """
                {"id":"cmpl-final","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
                "message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """.formatted(text);
    }

    private String structuredOutput(String json) {
        return finalText(json.trim().replace("\\", "\\\\").replace("\"", "\\\""));
    }

    private static String streamingToolCallChunks(String toolName, String escapedArgs) {
        return """
                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"%s","arguments":""}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"%s"}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                data: [DONE]

                """.formatted(toolName, escapedArgs);
    }

    private static String streamingTextChunks(String... pieces) {
        StringBuilder body = new StringBuilder();
        for (String piece : pieces) {
            body.append("data: {\"id\":\"c2\",\"object\":\"chat.completion.chunk\",\"created\":2,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"")
                    .append(piece)
                    .append("\"},\"finish_reason\":null}]}\n\n");
        }
        body.append("data: {\"id\":\"c2\",\"object\":\"chat.completion.chunk\",\"created\":2,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n");
        body.append("data: [DONE]\n\n");
        return body.toString();
    }

    private void startPartialThenStallServer(String text) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String chunk = "data: {\"id\":\"c2\",\"object\":\"chat.completion.chunk\",\"created\":2,"
                    + "\"model\":\"gpt-test\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\""
                    + text + "\"},\"finish_reason\":null}]}\n\n";
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(chunk.getBytes(StandardCharsets.UTF_8));
                out.flush();
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        server.start();
    }
}
