package com.mgdaas.whartonto.ai.agent.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class ToolResults {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private ToolResults() {
    }

    public static String applied(String entityId, String summary) {
        ObjectNode result = OBJECT_MAPPER.createObjectNode();
        result.put("status", "applied");
        result.put("entityId", value(entityId));
        result.put("summary", value(summary));
        return result.toString();
    }

    public static String failed(String errorCode, String reason) {
        ObjectNode result = OBJECT_MAPPER.createObjectNode();
        result.put("status", "failed");
        result.put("errorCode", value(errorCode));
        result.put("reason", value(reason));
        return result.toString();
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }
}
