package com.mgdaas.whartonto.integration.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TestDataSourceConnectionRequest(
        @NotBlank @Size(max = 64) String type,
        String configJson
) {
}
