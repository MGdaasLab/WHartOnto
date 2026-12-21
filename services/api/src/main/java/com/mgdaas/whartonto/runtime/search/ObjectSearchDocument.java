package com.mgdaas.whartonto.runtime.search;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.UUID;

public record ObjectSearchDocument(
        UUID projectId,
        UUID objectTypeId,
        UUID objectId,
        String primaryKey,
        JsonNode properties,
        String searchText,
        long objectVersion,
        LocalDateTime updatedAt
) {
}
