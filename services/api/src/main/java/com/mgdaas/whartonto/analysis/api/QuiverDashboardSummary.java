package com.mgdaas.whartonto.analysis.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.UUID;

public record QuiverDashboardSummary(
        UUID id,
        UUID projectId,
        String name,
        String description,
        UUID objectTypeId,
        JsonNode params,
        JsonNode cards,
        UUID ownerId,
        String visibility,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
