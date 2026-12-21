package com.mgdaas.whartonto.integration.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record UpdateMappingDraftRequest(
        @NotBlank String name,
        @NotNull UUID schemaSnapshotId,
        @Valid @NotNull List<MappingFieldRequest> fields,
        @Valid @NotNull List<LinkMappingRequest> linkMappings,
        UUID operationFieldId,
        String missingRowPolicy,
        Integer sourcePriority,
        String conflictPolicy,
        @NotNull LocalDateTime baseMappingUpdatedAt
) {
}
