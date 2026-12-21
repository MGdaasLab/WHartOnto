package com.mgdaas.whartonto.ai.agent;

import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import com.mgdaas.whartonto.ai.model.AiChatMessage;
import com.mgdaas.whartonto.ai.model.AiModelingContext;

import java.util.List;
import java.util.UUID;

public record TurnCommand(
        UUID projectId,
        ResolvedModelGatewayConfig config,
        String userMessage,
        List<AiChatMessage> history,
        AiModelingContext context
) {
    public TurnCommand {
        history = history == null ? List.of() : List.copyOf(history);
    }
}
