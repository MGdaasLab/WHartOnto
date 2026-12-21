package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.runtime.AgentExecutor;
import com.mgdaas.whartonto.ai.harness.service.AgentRunService;
import com.mgdaas.whartonto.ai.harness.tool.ModelingHarnessTools;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 5：AgentExecutor——统一 run 的建模执行器（HttpServer OpenAI 桩，照 AgentScopeRc5SpikeTests 模式）。
 *
 * <p>覆盖：纯文本完成路径（run COMPLETED、assistant_message 事件、skill_key 保持 NULL 语义）、
 * 显式 skillKey 不被覆盖、工具调用经 ToolGateway 桥接产生 tool_result 事件与 invocation、
 * WAITING_APPROVAL 短路（run 停在 WAITING_APPROVAL 不误标终态）、失败路径（run FAILED + errorCode）、
 * bogus-scenario run 收口 FAILED 而非异常逃逸（I-1 防御层）、
 * 终态后 finally 清理 ModelingHarnessTools 的 run 级 ctx。
 */
@SpringBootTest
@ActiveProfiles("test")
class AgentExecutorTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final CurrentUser ADMIN = new CurrentUser(
            UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin", "Admin", "a@t.cn", 0);

    @Autowired
    private AgentExecutor executor;
    @Autowired
    private AgentRunService runService;
    @Autowired
    private AgentRunMapper mapper;
    @Autowired
    private ModelingHarnessTools modelingHarnessTools;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private HttpServer server;

    @BeforeEach
    void resetProviderModels() {
        jdbcTemplate.update("DELETE FROM ai_agent_invocation");
        jdbcTemplate.update("DELETE FROM ai_agent_event");
        jdbcTemplate.update("DELETE FROM ai_agent_run");
        jdbcTemplate.update("DELETE FROM ai_provider_model");
        jdbcTemplate.update("DELETE FROM ai_provider_config");
    }

    @AfterEach
    void stopServer() {
        CurrentUserContext.clear();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void completesModelingRunWithAssistantMessageAndKeepsAutoSkillNull() throws Exception {
        startStreamingStubServer(index -> streamingTextChunks("已分析当前本体模型，暂无需修改。"));
        UUID modelId = insertProviderModel();
        AgentRun run = createRun(null, "帮我分析当前模型", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("COMPLETED");
        assertThat(finished.errorCode()).isNull();
        // skillKey 未显式指定：保持 NULL（"模型自选"语义，桩无技能加载调用时无从回填）
        assertThat(finished.skillKey()).isNull();
        List<AgentRunEvent> events = mapper.findEvents(run.id(), PROJECT_ID, 0);
        // 流式路径：文本以 assistant_delta 增量落事件，终态后不再补全文 assistant_message
        assertThat(events).extracting(AgentRunEvent::eventType)
                .containsExactly("run_started", "user_input", "assistant_delta", "run_status_changed");
        assertThat(events.get(2).payloadJson()).contains("已分析当前本体模型");
        // 终态后 workingChanges ctx 已清理：同 run 再取 context 是全新空上下文（事件数归零）
        assertThat(modelingHarnessTools.contextFor(finished).events()).isEmpty();
    }

    @Test
    void streamsMultipleAssistantDeltasAsOrderedEvents() throws Exception {
        // 同一次 SSE 响应含三个 content 块：执行器应对每块各落一条 assistant_delta，顺序与序号一致
        startStreamingStubServer(index -> streamingTextChunks("第一段。", "第二段。", "第三段。"));
        UUID modelId = insertProviderModel();
        AgentRun run = createRun(null, "多段分析", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("COMPLETED");
        List<AgentRunEvent> deltas = mapper.findEvents(run.id(), PROJECT_ID, 0).stream()
                .filter(event -> "assistant_delta".equals(event.eventType()))
                .toList();
        assertThat(deltas).hasSize(3);
        assertThat(deltas).extracting(event -> event.payloadJson())
                .containsExactly("{\"delta\":\"第一段。\"}", "{\"delta\":\"第二段。\"}", "{\"delta\":\"第三段。\"}");
        List<AgentRunEvent> all = mapper.findEvents(run.id(), PROJECT_ID, 0);
        assertThat(all).extracting(AgentRunEvent::eventType)
                .containsExactly("run_started", "user_input", "assistant_delta", "assistant_delta", "assistant_delta", "run_status_changed");
    }

    @Test
    void explicitSkillKeyIsPreservedAfterExecution() throws Exception {
        startStreamingStubServer(index -> streamingTextChunks("已按技能完成建模。"));
        UUID modelId = insertProviderModel();
        AgentRun run = createRun("ontology-modeling", "创建客户对象", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("COMPLETED");
        assertThat(finished.skillKey()).isEqualTo("ontology-modeling");
    }

    @Test
    void bridgesToolCallsThroughGatewayAndStopsAtWaitingApproval() throws Exception {
        startStreamingStubServer(index -> index == 1
                ? streamingToolCallChunks("ontology.objectType.create", "{\\\"name\\\":\\\"客户\\\",\\\"code\\\":\\\"customer\\\"}")
                : streamingTextChunks("好的，等待人工确认后继续。"));
        UUID modelId = insertProviderModel();
        // CONFIRMATION 模式：WRITE 工具首调 REQUIRE_APPROVAL
        AgentRun run = createRun(null, "创建客户对象", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        // 网关已置 WAITING_APPROVAL：执行器收到非 ALLOW 即 return，不把 run 误标 COMPLETED/FAILED
        assertThat(finished.status()).isEqualTo("WAITING_APPROVAL");
        List<AgentRunEvent> events = mapper.findEvents(run.id(), PROJECT_ID, 0);
        assertThat(events).extracting(AgentRunEvent::eventType)
                .containsExactly("run_started", "user_input", "approval_required");
        assertThat(mapper.findInvocationsByRun(run.id(), PROJECT_ID)).hasSize(1);
        // 中断轮无 assistant_message：模型循环未产生最终答复
        assertThat(events).extracting(AgentRunEvent::eventType).doesNotContain("assistant_message");
        // 即使停在 WAITING_APPROVAL，run 级 ctx 也被 finally 清理
        assertThat(modelingHarnessTools.contextFor(finished).events()).isEmpty();
    }

    @Test
    void subsequentToolCallsInSameTurnAreRejectedAfterApprovalPending() throws Exception {
        // 同一轮次两个 WRITE 工具调用：首个 REQUIRE_APPROVAL 置共享短路位后，
        // 第二个调用在桥接层直接拒绝——不产生第二条 PENDING_APPROVAL invocation
        startStreamingStubServer(index -> index == 1
                ? streamingTwoToolCallsChunks(
                        "ontology.objectType.create", "{\\\"name\\\":\\\"客户\\\",\\\"code\\\":\\\"customer\\\"}",
                        "ontology.linkType.create", "{\\\"source\\\":\\\"customer\\\",\\\"target\\\":\\\"customer\\\",\\\"name\\\":\\\"关联\\\",\\\"code\\\":\\\"rel\\\"}")
                : streamingTextChunks("等待人工确认后继续。"));
        UUID modelId = insertProviderModel();
        AgentRun run = createRun(null, "创建客户对象并加链接", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("WAITING_APPROVAL");
        // 只有第一个调用落库为 PENDING_APPROVAL：第二个被桥接短路
        assertThat(mapper.findInvocationsByRun(run.id(), PROJECT_ID)).hasSize(1);
        assertThat(mapper.findInvocationsByRun(run.id(), PROJECT_ID).get(0).toolName())
                .isEqualTo("ontology.objectType.create");
    }

    @Test
    void marksRunFailedWhenModelGatewayErrors() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] payload = "{\"error\":{\"message\":\"upstream exploded\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(500, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        UUID modelId = insertProviderModel();
        AgentRun run = createRun(null, "创建客户对象", modelId);

        executor.execute(PROJECT_ID, run.id());

        AgentRun finished = mapper.findRun(run.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("FAILED");
        assertThat(finished.errorCode()).isEqualTo("AI_MODEL_CALL_FAILED");
        assertThat(finished.errorMessage()).isNotBlank();
        assertThat(finished.finishedAt()).isNotNull();
        assertThat(modelingHarnessTools.contextFor(finished).events()).isEmpty();
    }

    @Test
    void resolvesProjectDefaultModelWhenRunModelIdIsNull() throws Exception {
        startStreamingStubServer(index -> streamingTextChunks("使用默认模型完成。"));
        UUID defaultModelId = insertProviderModel();
        assertThat(defaultModelId).isNotNull();
        AgentRun run = createRun(null, "分析一下", null);

        executor.execute(PROJECT_ID, run.id());

        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("COMPLETED");
    }

    @Test
    void skipsExecutionWhenRunHasNoUserInput() throws Exception {
        startStreamingStubServer(index -> streamingTextChunks("不应被调用。"));
        insertProviderModel();
        CurrentUserContext.set(ADMIN);
        AgentRun empty = runService.create(PROJECT_ID, "MODELING", null, "CONFIRMATION", null);

        executor.execute(PROJECT_ID, empty.id());

        // 无输入事件：软跳过，run 保持 RUNNING（非 FAILED），事件流只有 run_started
        AgentRun after = mapper.findRun(empty.id(), PROJECT_ID);
        assertThat(after.status()).isEqualTo("RUNNING");
        assertThat(mapper.findEvents(empty.id(), PROJECT_ID, 0))
                .extracting(AgentRunEvent::eventType).containsExactly("run_started");
    }

    @Test
    void executesWithRestoredInitiatorContextOnBareThread() throws Exception {
        // 复现异步线程的真实条件：清空 ThreadLocal 后执行——模型解析（ONTOLOGY_EDIT 校验）
        // 必须依赖执行器内部恢复的发起人上下文，而非测试线程残留
        startStreamingStubServer(index -> streamingTextChunks("空线程上执行完成。"));
        UUID modelId = insertProviderModel();
        AgentRun run = createRun(null, "空线程执行", modelId);

        CurrentUserContext.clear();
        executor.execute(PROJECT_ID, run.id());

        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("COMPLETED");
    }

    @Test
    void failsRunWithScenarioUnknownInsteadOfThrowing() throws Exception {
        // I-1 判别：bogus-scenario run 直接 execute 不异常逃逸——run 收口 FAILED +
        // errorCode=AI_SCENARIO_UNKNOWN（create 已拒，此为绕过 create 触发方的防御第二层）
        AgentRun unknown = insertBogusScenarioRun("bogus");

        executor.execute(PROJECT_ID, unknown.id());

        AgentRun finished = mapper.findRun(unknown.id(), PROJECT_ID);
        assertThat(finished.status()).isEqualTo("FAILED");
        assertThat(finished.errorCode()).isEqualTo("AI_SCENARIO_UNKNOWN");
        assertThat(finished.errorMessage()).contains("bogus");
        assertThat(finished.finishedAt()).isNotNull();
        // 终态事件已由 transitionTo 产生（run_started 来自直接插入，FAILED 事件来自 failRun）
        assertThat(mapper.findEvents(unknown.id(), PROJECT_ID, 0))
                .extracting(AgentRunEvent::eventType)
                .containsExactly("run_started", "run_status_changed");
    }

    @Test
    void rejectsNonRunningRunWithExceptionNotStatusOverwrite() throws Exception {
        AgentRun completed = createRunDirectly("MODELING", null, "完成即止", null);
        mapper.updateRunStatus(completed.id(), PROJECT_ID, "RUNNING", "CANCELLED", null, null);
        assertThat(assertThrowsCode(() -> executor.execute(PROJECT_ID, completed.id()), "AI_RUN_NOT_RUNNING"))
                .isNotBlank();
    }

    // ---- helpers ----

    /** 按请求序号取 body 的桩（1 起）。 */
    @FunctionalInterface
    private interface StubBody {
        String bodyFor(int requestIndex);
    }

    private interface ThrowingAction {
        void run() throws Exception;
    }

    /** 按请求序号返回 body 的桩：超出 bodies 长度的序号沿用最后一条 body。 */
    private void startStubServer(StubBody... bodies) throws Exception {
        AtomicInteger count = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int index = count.incrementAndGet();
            int slot = Math.min(index, bodies.length) - 1;
            respond(exchange, bodies[slot].bodyFor(index));
        });
        server.start();
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, String body) {
        try {
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    /** 按请求序号返回 SSE body 的流式桩：超出 slot 数沿用最后一个。 */
    private void startStreamingStubServer(StubBody bodies) throws Exception {
        AtomicInteger count = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            int index = count.incrementAndGet();
            String body = bodies.bodyFor(index);
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
    }

    /** SSE 文本块：每个 piece 一条 content delta + 终止块 + [DONE]。 */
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

    /** SSE 单工具调用块（参数经双重转义嵌入 SSE JSON）。 */
    private static String streamingToolCallChunks(String toolName, String escapedArgs) {
        return """
                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"%s","arguments":""}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"%s"}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                data: [DONE]

                """.formatted(toolName, escapedArgs);
    }

    /** SSE 同轮双工具调用块（并行批次短路测试用）。 */
    private static String streamingTwoToolCallsChunks(String firstTool, String firstArgs,
                                                       String secondTool, String secondArgs) {
        return """
                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"%s","arguments":""}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"%s"}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":1,"id":"call_2","type":"function","function":{"name":"%s","arguments":""}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{"tool_calls":[{"index":1,"function":{"arguments":"%s"}}]},"finish_reason":null}]}

                data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"gpt-test","choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                data: [DONE]

                """.formatted(firstTool, firstArgs, secondTool, secondArgs);
    }

    private AgentRun createRun(String skillKey, String message, UUID modelId) {
        return createRunDirectly("MODELING", skillKey, message, modelId);
    }

    /** 绕过 create 校验直插 bogus-scenario run：模拟未来新增触发方造出的非法 run（I-1 防御层测试用）。 */
    private AgentRun insertBogusScenarioRun(String scenario) {
        AgentRun run = new AgentRun(UUID.randomUUID(), PROJECT_ID, null, scenario, null, "PROJECT",
                "CONFIRMATION", "RUNNING", "USER",
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                null, null, null, 0, null, null, null, null, null);
        mapper.insertRun(run);
        appendEventDirect(run.id(), "run_started", "{}");
        return run;
    }

    private void appendEventDirect(UUID runId, String type, String payloadJson) {
        mapper.insertEvent(new AgentRunEvent(UUID.randomUUID(), runId, PROJECT_ID,
                mapper.nextEventSequence(runId), type, payloadJson, null));
    }

    private AgentRun createRunDirectly(String scenario, String skillKey, String message, UUID modelId) {
        CurrentUserContext.set(ADMIN);
        return runService.create(PROJECT_ID, scenario, skillKey, "CONFIRMATION", null, message, modelId);
    }

    private String assertThrowsCode(ThrowingAction action, String errorCode) {
        try {
            action.run();
            throw new AssertionError("Expected AppException with code " + errorCode);
        } catch (AppException exception) {
            assertThat(exception.getErrorCode()).isEqualTo(errorCode);
            return exception.getMessage();
        } catch (Exception exception) {
            throw new AssertionError("Unexpected exception type: " + exception, exception);
        }
    }

    /** 插入指向桩 server 的 enabled provider/model（JdbcTemplate 模式照 VibeModelingControllerTests）。 */
    private UUID insertProviderModel() throws Exception {
        if (server == null) {
            throw new IllegalStateException("stub server must be started before inserting provider model");
        }
        UUID providerId = UUID.randomUUID();
        UUID modelId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ai_provider_config (
                    id, project_id, name, provider_type, enabled, base_url, api_key, timeout_seconds, is_default, updated_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                providerId, PROJECT_ID, "Stub", "openai-compatible", true,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                "test-key", 30, true,
                UUID.fromString("00000000-0000-0000-0000-000000000001"));
        jdbcTemplate.update("""
                INSERT INTO ai_provider_model (
                    id, project_id, provider_id, display_name, model_name, enabled, is_default, sort_order
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                modelId, PROJECT_ID, providerId, "Stub Chat", "gpt-test", true, true, 10);
        return modelId;
    }

    private String toolCall(String id, String name, String arguments) {
        return """
                {"id":"cmpl-tool","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
                "message":{"role":"assistant","content":null,"tool_calls":[%s]},
                "finish_reason":"tool_calls"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """.formatted(toolCallEntry(id, name, arguments));
    }

    /** tool_calls 数组内的单个条目对象。 */
    private String toolCallEntry(String id, String name, String arguments) {
        return """
                {"id":"%s","type":"function","function":{"name":"%s","arguments":"%s"}}
                """.formatted(id, name, arguments.replace("\"", "\\\"")).trim();
    }

    /** 单条 assistant 消息携带两个 tool_calls（同轮并行批次）。 */
    private String twoToolCalls(String firstEntry, String secondEntry) {
        return """
                {"id":"cmpl-two","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
                "message":{"role":"assistant","content":null,"tool_calls":[%s,%s]},
                "finish_reason":"tool_calls"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """.formatted(firstEntry, secondEntry);
    }

    private String finalText(String text) {
        return """
                {"id":"cmpl-final","object":"chat.completion","created":1,"model":"gpt-test","choices":[{"index":0,
                "message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                """.formatted(text);
    }
}
