package com.mgdaas.whartonto.ai.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AiModelingResponse(
        String runId,
        String assistantMessage,
        List<AiToolEvent> toolEvents,
        List<String> warnings,
        Map<String, Object> usage,
        String conversationId
) {
    public AiModelingResponse {
        toolEvents = toolEvents == null ? List.of() : List.copyOf(toolEvents);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        usage = immutableMap(usage);
    }

    private static Map<String, Object> immutableMap(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }
}
