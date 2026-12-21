package com.mgdaas.whartonto.integration.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record MappingFieldRequest(
        @NotNull UUID sourceFieldId,
        @NotNull UUID targetPropertyId,
        @NotBlank String fieldRole,
        String transformExpression
) {
}
