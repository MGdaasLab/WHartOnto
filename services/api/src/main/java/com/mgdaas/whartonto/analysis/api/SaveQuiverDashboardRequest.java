package com.mgdaas.whartonto.analysis.api;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

public record SaveQuiverDashboardRequest(
        String name,
        String description,
        UUID objectTypeId,
        String visibility,
        JsonNode params,
        JsonNode cards,
        Long version
) {
}
