package com.mgdaas.whartonto.integration.api;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record MappingDraftSummary(
        UUID id,
        UUID mappingId,
        UUID schemaSnapshotId,
        String name,
        UUID operationFieldId,
        String missingRowPolicy,
        int sourcePriority,
        String conflictPolicy,
        UUID rebasedFromSchemaSnapshotId,
        LocalDateTime baseMappingUpdatedAt,
        LocalDateTime updatedAt,
        List<MappingFieldSummary> fields,
        List<LinkMappingSummary> linkMappings,
        List<MappingDraftWarning> warnings
) {
}
