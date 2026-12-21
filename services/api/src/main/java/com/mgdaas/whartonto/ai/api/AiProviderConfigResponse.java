package com.mgdaas.whartonto.ai.api;

import com.mgdaas.whartonto.ai.model.AiProviderConfig;
import com.mgdaas.whartonto.ai.model.AiProviderModel;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record AiProviderConfigResponse(
        UUID projectId,
        String name,
        String providerType,
        boolean enabled,
        String baseUrl,
        int timeoutSeconds,
        boolean defaultProvider,
        boolean apiKeyConfigured,
        String maskedApiKey,
        List<AiProviderModelResponse> models,
        LocalDateTime updatedAt,
        UUID id
) {
    public static AiProviderConfigResponse from(AiProviderConfig provider) {
        return new AiProviderConfigResponse(
                provider.getProjectId(),
                provider.getName(),
                provider.getProviderType(),
                provider.isEnabled(),
                provider.getBaseUrl(),
                provider.getTimeoutSeconds(),
                provider.isDefaultProvider(),
                notBlank(provider.getApiKey()),
                mask(provider.getApiKey()),
                provider.getModels().stream()
                        .sorted(Comparator.comparingInt(AiProviderModel::getSortOrder).thenComparing(AiProviderModel::getDisplayName))
                        .map(AiProviderModelResponse::from)
                        .toList(),
                provider.getUpdatedAt(),
                provider.getId()
        );
    }

    static String mask(String apiKey) {
        if (!notBlank(apiKey)) return "";
        String value = apiKey.trim();
        if (value.length() <= 8) return "****";
        return value.substring(0, 4) + "****" + value.substring(value.length() - 4);
    }

    static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
