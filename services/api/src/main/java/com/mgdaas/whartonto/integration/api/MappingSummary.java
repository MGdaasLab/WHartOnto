package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;

import java.util.List;
import java.util.UUID;

public record MappingSummary(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID objectTypeId,
        String name,
        MappingStatus status,
        UUID schemaSnapshotId,
        UUID operationFieldId,
        String missingRowPolicy,
        int sourcePriority,
        String conflictPolicy,
        int fieldCount,
        List<MappingFieldSummary> fields,
        List<LinkMappingSummary> linkMappings,
        boolean draftExists
) {
    public static MappingSummary from(
            OntologyMapping mapping,
            List<OntologyMappingField> fields,
            List<OntologyLinkMapping> linkMappings
    ) {
        return from(mapping, fields, linkMappings, false);
    }

    public static MappingSummary from(
            OntologyMapping mapping,
            List<OntologyMappingField> fields,
            List<OntologyLinkMapping> linkMappings,
            boolean draftExists
    ) {
        List<MappingFieldSummary> fieldSummaries = fields.stream()
                .map(MappingFieldSummary::from)
                .toList();
        return new MappingSummary(
                mapping.getId(),
                mapping.getProjectId(),
                mapping.getDatasetId(),
                mapping.getObjectTypeId(),
                mapping.getName(),
                mapping.getStatus(),
                mapping.getSchemaSnapshotId(),
                mapping.getOperationFieldId(),
                mapping.getMissingRowPolicy(),
                mapping.getSourcePriority(),
                mapping.getConflictPolicy(),
                fieldSummaries.size(),
                fieldSummaries,
                linkMappings.stream().map(LinkMappingSummary::from).toList(),
                draftExists
        );
    }
}
