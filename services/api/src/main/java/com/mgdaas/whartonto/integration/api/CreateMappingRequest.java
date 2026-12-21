package com.mgdaas.whartonto.integration.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record CreateMappingRequest(
        @NotBlank String name,
        @NotNull UUID datasetId,
        @NotNull UUID objectTypeId,
        UUID schemaSnapshotId,
        @Valid @NotEmpty List<MappingFieldRequest> fields,
        @Valid List<LinkMappingRequest> linkMappings,
        UUID operationFieldId,
        String missingRowPolicy,
        Integer sourcePriority,
        String conflictPolicy
) {
}
