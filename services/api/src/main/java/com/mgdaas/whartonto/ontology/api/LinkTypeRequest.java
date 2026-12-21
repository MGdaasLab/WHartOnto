package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record LinkTypeRequest(
        @NotBlank @Size(max = 64) String code,
        @NotBlank @Size(max = 128) String name,
        @Size(max = 2000) String description,
        @NotNull UUID sourceObjectTypeId,
        @NotNull UUID targetObjectTypeId,
        @NotBlank @Size(max = 32) String cardinality,
        String ruleJson
) {
}