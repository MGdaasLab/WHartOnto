package com.mgdaas.whartonto.mcp;

import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

/**
 * MCP 工具调用审计:复用 audit 域事件表,resource_type 固定为 MCP_TOOL,
 * payload 记录工具名、参数摘要、耗时与结果状态。
 */
public class McpAuditRecorder {
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public McpAuditRecorder(AuditEventService auditEventService, ObjectMapper objectMapper) {
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    public void recordToolCall(CurrentUser user, String toolName, Map<String, Object> arguments,
                               long elapsedMillis, boolean success) {
        try {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("tool", toolName);
            payload.put("args", arguments == null ? Map.of() : arguments);
            payload.put("elapsedMillis", elapsedMillis);
            payload.put("success", success);
            auditEventService.record(
                    null,
                    user.id(),
                    "MCP_TOOL_CALLED",
                    "MCP_TOOL",
                    toolName,
                    objectMapper.writeValueAsString(payload)
            );
        } catch (Exception ignored) {
            // 审计失败不阻断工具结果返回
        }
    }
}
