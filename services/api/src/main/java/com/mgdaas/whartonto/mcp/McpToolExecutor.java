package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.oauth.service.OAuthScopeCatalog;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * MCP 工具执行模板:统一处理身份重建、scope 门禁、审计与错误翻译。
 * 每个 tool 声明所需 scope(OAuthScopeCatalog):
 * - token 带 scope 集合(OAuth access token)时必须满足全部所需 scope,否则拒绝;
 * - token 无 scope 集合(PAT、会话)时不做 scope 门禁;
 * - "mcp" 是 MCP 端点总开关 scope,所有工具都隐含要求。
 * 业务/校验错误 -> Tool Execution Error(isError=true,模型可自纠错);
 * 未预期异常 -> 降级为固定文案的 isError 结果(不回传异常细节),完整堆栈进服务端日志。
 */
public class McpToolExecutor {
    public static final String TRANSPORT_KEY_USER = "whartonto.currentUser";

    private static final Logger LOGGER = LoggerFactory.getLogger(McpToolExecutor.class);

    private final ObjectMapper objectMapper;
    private final McpAuditRecorder auditRecorder;

    public McpToolExecutor(ObjectMapper objectMapper, McpAuditRecorder auditRecorder) {
        this.objectMapper = objectMapper;
        this.auditRecorder = auditRecorder;
    }

    public McpServerFeatures.SyncToolSpecification tool(
            String name, String description, Map<String, Object> schemaMap,
            BiFunction<CurrentUser, McpSchema.CallToolRequest, Object> action) {
        return tool(name, description, schemaMap, (McpSchema.ToolAnnotations) null, action);
    }

    /** 带所需 scope 便捷版本(无工具注解)。 */
    public McpServerFeatures.SyncToolSpecification tool(
            String name, String description, Map<String, Object> schemaMap,
            List<String> requiredScopes,
            BiFunction<CurrentUser, McpSchema.CallToolRequest, Object> action) {
        return tool(name, description, schemaMap, null, requiredScopes, action);
    }

    /** 带注解版本:readOnlyHint/destructiveHint/idempotentHint 供客户端做确认与提示。 */
    public McpServerFeatures.SyncToolSpecification tool(
            String name, String description, Map<String, Object> schemaMap,
            McpSchema.ToolAnnotations annotations,
            BiFunction<CurrentUser, McpSchema.CallToolRequest, Object> action) {
        return tool(name, description, schemaMap, annotations, List.of(), action);
    }

    /**
     * 带所需 scope 版本:requiredScopes 为 OAuthScopeCatalog 中的 scope,
     * OAuth token 必须全部具备才可调用(隐含还需 "mcp" 总开关)。
     */
    public McpServerFeatures.SyncToolSpecification tool(
            String name, String description, Map<String, Object> schemaMap,
            McpSchema.ToolAnnotations annotations,
            List<String> requiredScopes,
            BiFunction<CurrentUser, McpSchema.CallToolRequest, Object> action) {
        return tool(name, description, schemaMap, annotations, requiredScopes, Map.of(), action);
    }

    /**
     * 全量版本:toolMeta 会作为工具声明的 _meta 下发(MCP Apps 的
     * {@code _meta.ui.resourceUri} 等扩展元数据走这里);无法序列化的键会被忽略。
     */
    public McpServerFeatures.SyncToolSpecification tool(
            String name, String description, Map<String, Object> schemaMap,
            McpSchema.ToolAnnotations annotations,
            List<String> requiredScopes,
            Map<String, Object> toolMeta,
            BiFunction<CurrentUser, McpSchema.CallToolRequest, Object> action) {
        McpSchema.JsonSchema schema = new McpSchema.JsonSchema(
                (String) schemaMap.getOrDefault("type", "object"),
                schemaMap.get("properties") instanceof Map<?, ?> properties ? cast(properties) : Map.of(),
                schemaMap.get("required") instanceof List<?> required
                        ? required.stream().map(Object::toString).toList() : List.of(),
                Boolean.TRUE,
                Map.of(),
                Map.of()
        );
        McpSchema.Tool.Builder toolBuilder = McpSchema.Tool.builder()
                .name(name)
                .description(description)
                .inputSchema(schema);
        if (annotations != null) {
            toolBuilder.annotations(annotations);
        }
        if (toolMeta != null && !toolMeta.isEmpty()) {
            toolBuilder.meta(toolMeta);
        }
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(toolBuilder.build())
                .callHandler((exchange, request) -> {
                    CurrentUser user;
                    try {
                        user = McpServerConfig.requireUser(exchange);
                    } catch (IllegalStateException exception) {
                        return McpServerConfig.errorResult("Authentication required: valid Bearer token missing");
                    }
                    if (!hasRequiredScopes(user, requiredScopes)) {
                        return McpServerConfig.errorResult(scopeDeniedMessage(user, requiredScopes));
                    }
                    long startedAt = System.currentTimeMillis();
                    boolean success = false;
                    try {
                        CurrentUserContext.set(user);
                        Object result = action.apply(user, request);
                        success = true;
                        // 带 _meta.ui 的工具同时回 structuredContent(MCP Apps 数据通道,
                        // 宿主转发给 UI;文本通道照旧,模型上下文与纯文本宿主不受影响)。
                        if (toolMeta.containsKey("ui")) {
                            return McpServerConfig.structuredResult(objectMapper, result);
                        }
                        return McpServerConfig.textResult(objectMapper, result);
                    } catch (com.mgdaas.whartonto.common.error.AppException exception) {
                        return McpServerConfig.errorResult(
                                exception.getErrorCode() + ": " + exception.getMessage());
                    } catch (Exception exception) {
                        // 内部异常细节（SQL/堆栈/表名等）不回传调用方，只留日志供排障
                        LOGGER.error("MCP tool {} failed unexpectedly", name, exception);
                        return McpServerConfig.errorResult(
                                "INTERNAL: unexpected server error, see server logs for details");
                    } finally {
                        CurrentUserContext.clear();
                        if (auditRecorder != null) {
                            auditRecorder.recordToolCall(user, name, request.arguments(),
                                    System.currentTimeMillis() - startedAt, success);
                        }
                    }
                })
                .build();
    }

    /**
     * scope 门禁:
     * - token 未携带 scope 集合(PAT/会话) -> 不限制;
     * - 携带集合 -> 必须含 "mcp" 总开关,且含工具声明的全部 scope。
     */
    static boolean hasRequiredScopes(CurrentUser user, List<String> requiredScopes) {
        if (!user.isScopeConstrained()) {
            return true;
        }
        if (!user.hasTokenScope("mcp")) {
            return false;
        }
        for (String scope : requiredScopes) {
            if (!user.hasTokenScope(scope) || !OAuthScopeCatalog.contains(scope)) {
                return false;
            }
        }
        return true;
    }

    /** 拒绝时的提示文案:优先指出缺失的 "mcp" 总开关,否则列出工具所需 scope。 */
    static String scopeDeniedMessage(CurrentUser user, List<String> requiredScopes) {
        if (user.isScopeConstrained() && !user.hasTokenScope("mcp")) {
            return "OAUTH_SCOPE_REQUIRED: this token does not include the \"mcp\" scope, "
                    + "which is required to call any MCP tool";
        }
        return "OAUTH_SCOPE_REQUIRED: this tool requires scope ["
                + String.join(" ", requiredScopes.isEmpty() ? List.of("mcp") : requiredScopes)
                + "], grant it during consent or contact the app administrator";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> properties) {
        return (Map<String, Object>) properties;
    }
}
