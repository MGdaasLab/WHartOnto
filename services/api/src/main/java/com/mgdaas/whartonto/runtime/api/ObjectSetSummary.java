package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;

import java.time.LocalDateTime;
import java.util.UUID;

public record ObjectSetSummary(
        UUID id,
        UUID projectId,
        UUID objectTypeId,
        String name,
        String description,
        String mode,
        String visibility,
        UUID ownerId,
        ObjectQueryRequest query,
        long memberCount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
