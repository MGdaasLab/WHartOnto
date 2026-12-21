package com.mgdaas.whartonto.integration.api;

import java.util.UUID;

public record MappingDraftWarning(
        String code,
        String sourceFieldCode,
        UUID targetPropertyId,
        UUID linkTypeId,
        String message
) {
}
