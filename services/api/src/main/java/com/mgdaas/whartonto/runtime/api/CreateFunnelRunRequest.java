package com.mgdaas.whartonto.runtime.api;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateFunnelRunRequest(
        @NotNull UUID datasetVersionId,
        @NotNull UUID mappingId
) {
}
