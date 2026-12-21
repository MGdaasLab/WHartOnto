package com.mgdaas.whartonto.ai.model;

import java.util.List;

public record AiConversationMessageView(
        String role,
        String content,
        List<AiToolEvent> toolEvents,
        List<AiMessageSegment> segments
) {
    public AiConversationMessageView {
        toolEvents = List.copyOf(toolEvents);
        segments = segments == null ? List.of() : List.copyOf(segments);
    }

    public AiConversationMessageView(String role, String content, List<AiToolEvent> toolEvents) {
        this(role, content, toolEvents, null);
    }
}
