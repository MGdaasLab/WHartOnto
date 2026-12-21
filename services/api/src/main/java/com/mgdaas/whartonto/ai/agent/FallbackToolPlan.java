package com.mgdaas.whartonto.ai.agent;

import java.util.List;

public record FallbackToolPlan(List<FallbackToolCall> toolCalls) {
    public FallbackToolPlan {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }
}
