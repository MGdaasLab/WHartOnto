package com.mgdaas.whartonto.ai.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record AiToolEvent(
        String toolCallId,
        String type,
        AiToolStatus status,
        String message,
        Map<String, Object> change,
        String targetRef,
        String errorCode
) {
    public AiToolEvent {
        change = immutableMap(change);
    }

    public static AiToolEvent applied(
            String toolCallId,
            String type,
            String message,
            Map<String, Object> change,
            String targetRef
    ) {
        return new AiToolEvent(toolCallId, type, AiToolStatus.APPLIED, message, change, targetRef, null);
    }

    public static AiToolEvent failed(
            String toolCallId,
            String type,
            String message,
            String targetRef,
            String errorCode
    ) {
        return new AiToolEvent(toolCallId, type, AiToolStatus.FAILED, message, Collections.emptyMap(), targetRef, errorCode);
    }

    private static Map<String, Object> immutableMap(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }
}
