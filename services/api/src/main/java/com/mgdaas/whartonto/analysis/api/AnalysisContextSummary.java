package com.mgdaas.whartonto.analysis.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;

import java.time.LocalDateTime;
import java.util.UUID;

public record AnalysisContextSummary(
        UUID id,
        UUID projectId,
        String sourceType,
        UUID objectSetId,
        String objectSetName,
        ObjectQueryRequest query,
        UUID objectTypeId,
        JsonNode summary,
        LocalDateTime createdAt
) {
}
