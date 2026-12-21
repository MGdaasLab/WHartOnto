package com.mgdaas.whartonto.ai.harness.model;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AgentRun(
        UUID id,
        UUID projectId,
        UUID conversationId,
        String scenario,
        String skillKey,
        String skillScope,
        String executionMode,
        String status,
        String principalType,
        UUID principalId,
        UUID modelId,
        String leaseOwner,
        OffsetDateTime leaseUntil,
        long version,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime finishedAt,
        String errorCode,
        String errorMessage
) {
}
