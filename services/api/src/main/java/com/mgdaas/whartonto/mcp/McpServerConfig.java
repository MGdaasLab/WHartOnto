package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.McpTransportContextExtractor;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MCP Server 装配:官方 Java SDK 的 Streamable HTTP Servlet 传输 + 同步工具。
 * 身份链路: McpBearerAuthFilter 将 CurrentUser 写入 request attribute ->
 * contextExtractor 提取为 transport context 元数据 -> 工具 handler 经 exchange 取回,
 * 在工具执行线程内重建 CurrentUserContext(工具线程不经过滤器的 ThreadLocal)。
 */
@Configuration
public class McpServerConfig {

    @Bean
    public HttpServletStreamableServerTransportProvider mcpTransportProvider(McpToolCatalog catalog) {
        HttpServletStreamableServerTransportProvider provider = HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint("/mcp")
                .contextExtractor((McpTransportContextExtractor<jakarta.servlet.http.HttpServletRequest>) request -> {
                    Object user = request.getAttribute(McpBearerAuthFilter.REQUEST_ATTRIBUTE_CURRENT_USER);
                    if (user instanceof CurrentUser currentUser) {
                        return McpTransportContext.create(Map.of(
                                McpToolExecutor.TRANSPORT_KEY_USER, currentUser));
                    }
                    return McpTransportContext.EMPTY;
                })
                .build();
        List<McpServerFeatures.SyncToolSpecification> tools = new ArrayList<>(catalog.tools());
        McpServer.sync(provider)
                .serverInfo("whartonto", "0.1.0")
                .capabilities(McpSchema.ServerCapabilities.builder()
                        .tools(false)
                        // MCP Apps:声明 resources 能力,ui:// 资源经 resources/read 读取。
                        // 不开 listChanged(静态模板无需变更通知);UI 资源主要靠工具
                        // _meta.ui.resourceUri 发现,spec 允许不进 resources/list。
                        .resources(false, false)
                        .build())
                .tools(tools)
                .resources(McpChartAppResource.specification())
                .build();
        return provider;
    }

    static McpSchema.CallToolResult textResult(ObjectMapper mapper, Object value) {
        try {
            return McpSchema.CallToolResult.builder()
                    .addTextContent(mapper.writeValueAsString(value))
                    .build();
        } catch (Exception exception) {
            return McpSchema.CallToolResult.builder()
                    .addTextContent("{\"error\":\"serialization_failed\"}")
                    .isError(true)
                    .build();
        }
    }

    /**
     * MCP Apps 双通道结果:同一份业务结果同时以 structuredContent(宿主转发给 UI
     * 渲染,不进模型上下文)与 text(模型上下文 + 纯文本宿主兜底)返回。
     */
    static McpSchema.CallToolResult structuredResult(ObjectMapper mapper, Object value) {
        try {
            return McpSchema.CallToolResult.builder()
                    .addTextContent(mapper.writeValueAsString(value))
                    .structuredContent(value)
                    .build();
        } catch (Exception exception) {
            return McpSchema.CallToolResult.builder()
                    .addTextContent("{\"error\":\"serialization_failed\"}")
                    .isError(true)
                    .build();
        }
    }

    static McpSchema.CallToolResult errorResult(String message) {
        return McpSchema.CallToolResult.builder()
                .addTextContent(message)
                .isError(true)
                .build();
    }

    static CurrentUser requireUser(McpSyncServerExchange exchange) {
        Object value = exchange.transportContext().get(TRANSPORT_KEY_USER);
        if (value instanceof CurrentUser user) {
            return user;
        }
        throw new IllegalStateException("No authenticated user on MCP exchange");
    }

    static final String TRANSPORT_KEY_USER = "whartonto.currentUser";
}
