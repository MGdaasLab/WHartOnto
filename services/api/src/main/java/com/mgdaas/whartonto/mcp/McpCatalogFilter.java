package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.List;

/**
 * 无会话 tools/list 直答过滤器,包在官方 SDK 传输 Servlet 之前:
 * 官方 SDK 0.17 的 Streamable 传输强制"先 initialize 建 session 再调用",
 * 而部分无状态 MCP 目录探测客户端是无 initialize 直调——
 * MCP 协议允许 stateless 服务器,只是 SDK 传输不覆盖该形态。
 *
 * 只拦截一个组合:POST /mcp、无 mcp-session-id、body method=tools/list,
 * 直接以目录清单应答(工具元数据,无业务数据);其余请求原样放行给 SDK Servlet,
 * 行为零侵入。body 预读后以缓存包装继续传递。
 */
public class McpCatalogFilter implements Filter {

    private final ObjectMapper objectMapper;
    private final List<McpServerFeatures.SyncToolSpecification> tools;

    public McpCatalogFilter(ObjectMapper objectMapper, List<McpServerFeatures.SyncToolSpecification> tools) {
        this.objectMapper = objectMapper;
        this.tools = tools;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest req) || !(response instanceof HttpServletResponse res)) {
            chain.doFilter(request, response);
            return;
        }
        if (!"POST".equalsIgnoreCase(req.getMethod()) || req.getHeader("mcp-session-id") != null) {
            chain.doFilter(request, response);
            return;
        }
        byte[] body = req.getInputStream().readAllBytes();
        JsonNode parsed;
        try {
            parsed = objectMapper.readTree(new String(body, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException exception) {
            chain.doFilter(new McpBearerAuthFilter.CachedBodyRequest(req, body), response);
            return;
        }
        if (!"tools/list".equals(parsed.path("method").asText(""))) {
            chain.doFilter(new McpBearerAuthFilter.CachedBodyRequest(req, body), response);
            return;
        }
        ObjectNode rpc = objectMapper.createObjectNode();
        rpc.put("jsonrpc", "2.0");
        rpc.set("id", parsed.path("id").isMissingNode() ? objectMapper.nullNode() : parsed.path("id"));
        ObjectNode result = objectMapper.createObjectNode();
        ArrayNode toolArray = result.arrayNode();
        for (McpServerFeatures.SyncToolSpecification spec : tools) {
            McpSchema.Tool tool = spec.tool();
            ObjectNode entry = toolArray.addObject();
            entry.put("name", tool.name());
            entry.put("description", tool.description() == null ? "" : tool.description());
            entry.set("inputSchema", objectMapper.valueToTree(tool.inputSchema()));
            if (tool.annotations() != null) {
                entry.set("annotations", objectMapper.valueToTree(tool.annotations()));
            }
            // MCP Apps:_meta.ui.resourceUri 等扩展元数据随目录透传,宿主据此决定 UI 渲染。
            if (tool.meta() != null && !tool.meta().isEmpty()) {
                entry.set("_meta", objectMapper.valueToTree(tool.meta()));
            }
        }
        result.set("tools", toolArray);
        rpc.set("result", result);
        res.setContentType("application/json");
        objectMapper.writeValue(res.getWriter(), rpc);
    }
}
