package com.mgdaas.whartonto.integration.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record LinkMappingRequest(
        @NotNull UUID linkTypeId,
        @NotNull UUID sourceFieldId,
        @NotBlank String direction,
        String orphanPolicy
) {
}
