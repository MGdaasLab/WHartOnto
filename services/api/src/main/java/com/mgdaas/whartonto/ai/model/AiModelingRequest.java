package com.mgdaas.whartonto.ai.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record AiModelingRequest(
        @NotNull UUID branchId,
        @NotNull UUID modelId,
        @NotBlank String message,
        List<@Valid AiChatMessage> messages,
        boolean autoCreateNodes,
        @NotNull @Valid AiModelingContext context,
        UUID conversationId
) {
    public AiModelingRequest {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
