package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpAsyncServerExchange;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpLoggableSession;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MCP 工具执行模板的错误翻译契约：
 * 业务错误 -> "错误码: 消息"（可自纠错）；
 * 未预期异常 -> 固定文案 INTERNAL，不回传异常消息（SQL/表名/堆栈等内部细节不泄漏）。
 */
class McpToolExecutorErrorTranslationTests {

    private static final CurrentUser USER =
            new CurrentUser(java.util.UUID.randomUUID(), "tester", "Tester", "t@t.cn", 0);

    private final McpToolExecutor executor = new McpToolExecutor(new ObjectMapper(), null);

    @Test
    void appExceptionKeepsBusinessErrorCodeForSelfCorrection() {
        McpServerFeatures.SyncToolSpecification spec = executor.tool(
                "demo.biz", "demo", Map.of(),
                (user, request) -> {
                    throw new com.mgdaas.whartonto.common.error.AppException(
                            "ACTION_OBJECT_NOT_FOUND", "target objects not found: [x]");
                });
        String text = call(spec);
        assertThat(text).startsWith("ACTION_OBJECT_NOT_FOUND: ");
    }

    @Test
    void unexpectedExceptionDoesNotLeakInternalDetails() {
        RuntimeException boom = new IllegalStateException(
                "Connection refused; SQL Error: 23503 insert into \"action_run_object_result\" "
                        + "violates foreign key constraint");
        McpServerFeatures.SyncToolSpecification spec = executor.tool(
                "demo.boom", "demo", Map.of(),
                (user, request) -> {
                    throw boom;
                });
        String text = call(spec);
        assertThat(text).isEqualTo("INTERNAL: unexpected server error, see server logs for details");
        assertThat(text).doesNotContain("action_run_object_result", "foreign key", "SQL", "Connection refused");
    }

    /** 构造带当前用户 transport context 的同步 exchange（不依赖真实传输层）。 */
    private McpSyncServerExchange authenticatedExchange() {
        McpLoggableSession session = new McpLoggableSession() {
            @Override
            public void setMinLoggingLevel(McpSchema.LoggingLevel minLoggingLevel) {
            }

            @Override
            public boolean isNotificationForLevelAllowed(McpSchema.LoggingLevel loggingLevel) {
                return false;
            }

            @Override
            public <T> reactor.core.publisher.Mono<T> sendRequest(
                    String method, Object requestParams, io.modelcontextprotocol.json.TypeRef<T> typeRef) {
                return reactor.core.publisher.Mono.empty();
            }

            @Override
            public reactor.core.publisher.Mono<Void> sendNotification(String method, Object params) {
                return reactor.core.publisher.Mono.empty();
            }

            @Override
            public reactor.core.publisher.Mono<Void> closeGracefully() {
                return reactor.core.publisher.Mono.empty();
            }

            @Override
            public void close() {
            }
        };
        McpAsyncServerExchange async = new McpAsyncServerExchange(
                "test-session", session,
                new McpSchema.ClientCapabilities(null, null, null, null),
                new McpSchema.Implementation("tester", "1.0"),
                McpTransportContext.create(Map.of(McpToolExecutor.TRANSPORT_KEY_USER, USER)));
        return new McpSyncServerExchange(async);
    }

    private String call(McpServerFeatures.SyncToolSpecification spec) {
        McpSchema.CallToolResult result = spec.callHandler()
                .apply(authenticatedExchange(), new McpSchema.CallToolRequest("demo", Map.of()));
        assertThat(result.isError()).isTrue();
        return ((McpSchema.TextContent) result.content().get(0)).text();
    }
}
