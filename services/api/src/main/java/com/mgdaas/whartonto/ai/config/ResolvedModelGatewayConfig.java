package com.mgdaas.whartonto.ai.config;

import java.util.UUID;

public record ResolvedModelGatewayConfig(
        boolean enabled,
        UUID providerId,
        UUID modelId,
        String provider,
        String baseUrl,
        String apiKey,
        String model,
        int timeoutSeconds,
        boolean modelConfigured
) {
    public boolean hasUsableCredentials() {
        return notBlank(baseUrl) && hasRequiredApiKey() && modelConfigured && notBlank(model);
    }

    private boolean hasRequiredApiKey() {
        if (!AiProviderTypes.requiresApiKey(provider)) {
            return true;
        }
        return notBlank(apiKey);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
