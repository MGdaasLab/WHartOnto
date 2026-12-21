package com.mgdaas.whartonto.action.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ActionDtos {
    private ActionDtos() {
    }

    public record ParameterDefinition(
            String name,
            String label,
            String type,
            boolean required,
            List<String> enumValues
    ) {
    }

    public record PropertyRule(
            UUID propertyId,
            String propertyCode,
            String valueSource,
            String paramName,
            String staticValue
    ) {
    }

    public record Precondition(
            UUID propertyId,
            String propertyCode,
            String operator,
            String value
    ) {
    }

    public record WebhookSideEffect(
            String method,
            String url,
            String event,
            String headersJson,
            String hmacSecret,
            String payloadTemplate
    ) {
    }

    public record SaveActionTypeRequest(
            String code,
            String name,
            String description,
            UUID targetObjectTypeId,
            String status,
            List<ParameterDefinition> parameters,
            List<PropertyRule> propertyRules,
            List<Precondition> preconditions,
            List<WebhookSideEffect> webhooks
    ) {
    }

    public record ActionTypeSummary(
            UUID id,
            String code,
            String name,
            String description,
            UUID targetObjectTypeId,
            String targetObjectTypeName,
            String status,
            List<ParameterDefinition> parameters,
            List<PropertyRule> propertyRules,
            List<Precondition> preconditions,
            List<WebhookSideEffect> webhooks,
            long version,
            String updatedAt
    ) {
    }

    public record ExecuteActionRequest(
            String requestId,
            Map<String, Object> params,
            List<UUID> objectIds,
            UUID objectSetId
    ) {
    }

    public record ObjectResultSummary(
            UUID objectId,
            String primaryKey,
            String status,
            String errorCode,
            String errorMessage,
            int appliedEditCount
    ) {
    }

    public record SideEffectSummary(
            UUID id,
            String deliveryType,
            String method,
            String status,
            int attempts,
            int maxAttempts,
            String nextAttemptAt,
            String lastError,
            String dispatchedAt,
            String payloadPreview
    ) {
    }

    public record ActionRunSummary(
            UUID id,
            UUID actionTypeId,
            String actionTypeName,
            String requestId,
            String status,
            String targetSource,
            int targetCount,
            int succeeded,
            int failed,
            String requestedBy,
            String errorCode,
            String errorMessage,
            String startedAt,
            String finishedAt,
            boolean reverted,
            List<ObjectResultSummary> objectResults,
            List<SideEffectSummary> sideEffects
    ) {
    }

    public record RevertSummary(
            UUID runId,
            String status,
            int revertedEditCount,
            List<UUID> affectedObjectIds
    ) {
    }

    public record ActionTypePage(
            List<ActionTypeSummary> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    public record ActionRunPage(
            List<ActionRunSummary> items,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }
}
