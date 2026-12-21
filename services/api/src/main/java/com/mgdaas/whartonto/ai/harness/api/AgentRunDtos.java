package com.mgdaas.whartonto.ai.harness.api;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class AgentRunDtos {
    private AgentRunDtos() {
    }

    public record CreateRunRequest(String scenario, String skillKey, String executionMode, UUID conversationId,
                                   String message, UUID modelId) {
    }

    public record ApprovalRequest(boolean approved, String expectedArgsHash) {
    }

    public record CreateRunResponse(String runId, String status, String skillKey, String executionMode) {
    }

    public record RunSummaryLite(
            String id,
            String title,
            String status,
            String skillKey,
            String executionMode,
            String scenario,
            OffsetDateTime createdAt
    ) {
    }

    public record EventDto(long sequence, String type, String payload) {
    }

    public record ApprovalDto(String status, String resultJson, String errorCode) {
    }

    public record InvocationDtoLite(String id, String toolName, String status, String risk) {
    }
}
