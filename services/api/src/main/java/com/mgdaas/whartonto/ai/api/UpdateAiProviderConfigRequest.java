package com.mgdaas.whartonto.ai.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateAiProviderConfigRequest(
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 64) String providerType,
        boolean enabled,
        @Size(max = 512) String baseUrl,
        String apiKey,
        Boolean clearApiKey,
        Integer timeoutSeconds,
        Boolean defaultProvider,
        @NotNull List<@Valid UpdateAiProviderModelRequest> models
) {
    public UpdateAiProviderConfigRequest {
        models = models == null ? List.of() : List.copyOf(models);
    }
}
