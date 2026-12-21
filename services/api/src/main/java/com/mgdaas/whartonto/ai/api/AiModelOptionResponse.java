package com.mgdaas.whartonto.ai.api;

import java.util.UUID;

public record AiModelOptionResponse(
        UUID id,
        UUID providerId,
        String providerName,
        String providerType,
        String displayName,
        String modelName,
        boolean defaultModel
) {
}
