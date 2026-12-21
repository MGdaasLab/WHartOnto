package com.mgdaas.whartonto.ai.harness.model;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AgentInvocation(
        UUID id,
        UUID runId,
        UUID projectId,
        String toolName,
        String argsJson,
        String argsHash,
        String risk,
        String executionMode,
        String decision,
        String status,
        String idempotencyKey,
        String resultJson,
        String errorCode,
        UUID approvedBy,
        OffsetDateTime approvedAt,
        OffsetDateTime expiresAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
