package com.mgdaas.whartonto.ai.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record AiConversationSnapshot(
        UUID conversationId,
        String title,
        LocalDateTime updatedAt,
        List<AiConversationMessageView> messages
) {
    public AiConversationSnapshot {
        messages = List.copyOf(messages);
    }
}
