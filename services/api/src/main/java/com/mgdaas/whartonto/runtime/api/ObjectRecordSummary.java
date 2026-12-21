package com.mgdaas.whartonto.runtime.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.UUID;

public record ObjectRecordSummary(
        UUID id,
        UUID objectTypeId,
        String primaryKey,
        String objectKey,
        JsonNode properties,
        long objectVersion,
        UUID ontologyVersionId,
        UUID sourceVersion,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
