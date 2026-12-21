package com.mgdaas.whartonto.ai.agent;

import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiToolEvent;

import java.util.List;
import java.util.Map;

public record ModelingTurnEvent(
        String type,
        String delta,
        String toolName,
        AiToolEvent toolEvent,
        TurnResult result,
        String errorCode,
        String message,
        String runId,
        String conversationId
) {
    public static ModelingTurnEvent assistantDelta(String delta) {
        return new ModelingTurnEvent("assistant_delta", delta, null, null, null, null, null, null, null);
    }

    public static ModelingTurnEvent toolCall(String toolName) {
        return new ModelingTurnEvent("tool_call", null, toolName, null, null, null, null, null, null);
    }

    public static ModelingTurnEvent toolResult(AiToolEvent toolEvent) {
        return new ModelingTurnEvent("tool_result", null, null, toolEvent, null, null, null, null, null);
    }

    public static ModelingTurnEvent completed(TurnResult result) {
        return new ModelingTurnEvent("turn_completed", null, null, null, result, null, null, null, null);
    }

    public static ModelingTurnEvent error(String errorCode, String message) {
        return error(errorCode, message, new TurnResult(
                "",
                List.of(),
                List.of(),
                Map.of(),
                List.of(AiMessageSegment.error(errorCode, message))
        ));
    }

    public static ModelingTurnEvent error(String errorCode, String message, TurnResult partialResult) {
        return new ModelingTurnEvent(
                "error", null, null, null, partialResult, errorCode, message, null, null);
    }

    public ModelingTurnEvent withRunId(String runId) {
        return new ModelingTurnEvent(type, delta, toolName, toolEvent, result, errorCode, message, runId, conversationId);
    }

    public ModelingTurnEvent withConversationId(String conversationId) {
        return new ModelingTurnEvent(type, delta, toolName, toolEvent, result, errorCode, message, runId, conversationId);
    }
}
