package com.mgdaas.whartonto.runtime.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

public record ObjectPropertyLineageSummary(
        String propertyCode,
        JsonNode value,
        UUID mappingId,
        UUID sourceVersion,
        UUID sourceRunId,
        int sourcePriority,
        String conflictPolicy,
        boolean winner
) {
}
