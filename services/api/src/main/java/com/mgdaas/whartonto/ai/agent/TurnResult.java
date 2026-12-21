package com.mgdaas.whartonto.ai.agent;

import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiToolEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record TurnResult(
        String assistantMessage,
        List<AiToolEvent> toolEvents,
        List<String> warnings,
        Map<String, Object> usage,
        List<AiMessageSegment> segments
) {
    public TurnResult {
        toolEvents = toolEvents == null ? List.of() : List.copyOf(toolEvents);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        usage = usage == null || usage.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(usage));
        segments = segments == null || segments.isEmpty()
                ? defaultSegments(assistantMessage, toolEvents)
                : List.copyOf(segments);
    }

    public TurnResult(
            String assistantMessage,
            List<AiToolEvent> toolEvents,
            List<String> warnings,
            Map<String, Object> usage
    ) {
        this(assistantMessage, toolEvents, warnings, usage, null);
    }

    // 非流式路径没有时序信息，按现有展示约定合成：工具事件在前、文本在后。
    private static List<AiMessageSegment> defaultSegments(String assistantMessage, List<AiToolEvent> toolEvents) {
        List<AiMessageSegment> segments = new ArrayList<>();
        toolEvents.forEach(event -> segments.add(AiMessageSegment.tool(event)));
        if (assistantMessage != null && !assistantMessage.isBlank()) {
            segments.add(AiMessageSegment.text(assistantMessage));
        }
        return List.copyOf(segments);
    }
}
