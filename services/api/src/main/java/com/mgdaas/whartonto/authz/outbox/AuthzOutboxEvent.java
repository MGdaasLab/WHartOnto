package com.mgdaas.whartonto.authz.outbox;

import java.time.LocalDateTime;
import java.util.UUID;

public record AuthzOutboxEvent(
        UUID id,
        String aggregateType,
        UUID aggregateId,
        long sequence,
        String eventType,
        String payload,
        String status,
        int attempts,
        LocalDateTime availableAt,
        LocalDateTime createdAt
) {
}
