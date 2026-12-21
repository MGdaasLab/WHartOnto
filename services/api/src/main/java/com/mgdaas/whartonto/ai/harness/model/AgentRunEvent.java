package com.mgdaas.whartonto.ai.harness.model;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AgentRunEvent(
        UUID id,
        UUID runId,
        UUID projectId,
        long sequenceNumber,
        String eventType,
        String payloadJson,
        OffsetDateTime createdAt
) {
}
