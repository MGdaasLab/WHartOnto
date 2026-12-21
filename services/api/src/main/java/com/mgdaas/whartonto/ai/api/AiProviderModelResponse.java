package com.mgdaas.whartonto.ai.api;

import com.mgdaas.whartonto.ai.model.AiProviderModel;

import java.util.UUID;

public record AiProviderModelResponse(
        UUID id,
        UUID providerId,
        String displayName,
        String modelName,
        boolean enabled,
        boolean defaultModel,
        int sortOrder
) {
    public static AiProviderModelResponse from(AiProviderModel model) {
        return new AiProviderModelResponse(
                model.getId(),
                model.getProviderId(),
                model.getDisplayName(),
                model.getModelName(),
                model.isEnabled(),
                model.isDefaultModel(),
                model.getSortOrder()
        );
    }
}
