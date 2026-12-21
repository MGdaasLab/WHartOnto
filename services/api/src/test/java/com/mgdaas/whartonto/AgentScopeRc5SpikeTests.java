package com.mgdaas.whartonto;

import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;
import io.agentscope.core.tool.Toolkit;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AgentScopeRc5SpikeTests {
    private static final String TOOL_CALL_RESPONSE = """
            {"id":"cmpl-1","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
            "message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function",
            "function":{"name":"create_object_type","arguments":"{\\"name\\":\\"客户\\",\\"code\\":\\"customer\\"}"}}]},
            "finish_reason":"tool_calls"}],
            "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}
            """;
    private static final String FINAL_RESPONSE = """
            {"id":"cmpl-2","object":"chat.completion","created":2,"model":"gpt-test","choices":[{"index":0,
            "message":{"role":"assistant","content":"已创建客户对象。"},"finish_reason":"stop"}],
            "usage":{"prompt_tokens":20,"completion_tokens":8,"total_tokens":28}}
            """;

    private final List<String> toolInvocations = new CopyOnWriteArrayList<>();
    private final List<String> requestPaths = new CopyOnWriteArrayList<>();
    private final List<String> requestBodies = new CopyOnWriteArrayList<>();

    @Test
    void reActLoopRoundTripsNativeToolCallsAgainstOpenAiCompatibleStub() throws Exception {
        AtomicInteger requestCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestPaths.add(exchange.getRequestURI().getPath());
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String body = requestCount.incrementAndGet() == 1 ? TOOL_CALL_RESPONSE : FINAL_RESPONSE;
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        try {
            Toolkit toolkit = new Toolkit();
            toolkit.registerTool(new SpikeTools());

            ReActAgent agent = ReActAgent.builder()
                    .name("spike")
                    .sysPrompt("You are a modeling assistant. Use tools.")
                    .model(OpenAIChatModel.builder()
                            .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1")
                            .apiKey("test-key")
                            .modelName("gpt-test")
                            .stream(false)
                            .build())
                    .toolkit(toolkit)
                    .maxIters(5)
                    .build();

            Msg userMsg = Msg.builder()
                    .role(MsgRole.USER)
                    .content(TextBlock.builder().text("创建客户对象").build())
                    .build();
            Msg reply = agent.call(userMsg).block(Duration.ofSeconds(30));

            System.out.println("SPIKE requestPaths=" + requestPaths);
            System.out.println("SPIKE requestBodies=" + requestBodies);
            System.out.println("SPIKE reply=" + (reply == null ? null : reply.getTextContent()));
            assertThat(toolInvocations).containsExactly("create_object_type:客户:customer");
            assertThat(reply).isNotNull();
            assertThat(reply.getTextContent()).contains("已创建客户对象");
            assertThat(requestCount.get()).isEqualTo(2);
            assertThat(requestPaths).isNotEmpty();
        } finally {
            server.stop(0);
        }
    }

    class SpikeTools {
        @Tool(name = "create_object_type", description = "创建对象类型")
        public String createObjectType(
                @ToolParam(name = "name", description = "对象名") String name,
                @ToolParam(name = "code", description = "对象编码") String code) {
            toolInvocations.add("create_object_type:" + name + ":" + code);
            return "{\"status\":\"applied\",\"entityId\":\"obj-1\"}";
        }
    }
}
