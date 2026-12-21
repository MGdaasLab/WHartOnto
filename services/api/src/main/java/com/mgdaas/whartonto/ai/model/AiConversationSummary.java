package com.mgdaas.whartonto.ai.model;

import java.time.LocalDateTime;
import java.util.UUID;

public record AiConversationSummary(
        UUID id,
        UUID branchId,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
