package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ObjectTypeRequest(
        @NotBlank @Size(max = 64) String code,
        @NotBlank @Size(max = 128) String name,
        @Size(max = 2000) String description,
        @Size(max = 64) String primaryKeyProperty
) {
}
