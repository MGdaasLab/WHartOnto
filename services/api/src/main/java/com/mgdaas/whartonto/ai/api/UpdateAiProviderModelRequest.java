package com.mgdaas.whartonto.ai.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateAiProviderModelRequest(
        UUID id,
        @NotBlank @Size(max = 128) String displayName,
        @NotBlank @Size(max = 128) String modelName,
        boolean enabled,
        boolean defaultModel,
        Integer sortOrder
) {
}
