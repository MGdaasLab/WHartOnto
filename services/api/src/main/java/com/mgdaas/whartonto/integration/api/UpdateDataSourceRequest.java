package com.mgdaas.whartonto.integration.api;

import jakarta.validation.constraints.Size;

public record UpdateDataSourceRequest(
        @Size(max = 128)
        String name,
        @Size(max = 32)
        String status,
        String configJson
) {
}
