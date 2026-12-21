package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PropertyRequest(
        @NotBlank @Size(max = 64) String code,
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 64) String dataType,
        boolean required,
        String ruleJson,
        @Size(max = 255) String sourceRef,
        @NotNull Integer sortOrder
) {
}