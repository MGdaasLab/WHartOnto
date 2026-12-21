package com.mgdaas.whartonto.integration.api;

import java.util.List;

public record MappingValidationResponse(
        boolean valid,
        List<String> errors
) {
}
