package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.DataField;

import java.util.UUID;

public record FieldSummary(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID schemaSnapshotId,
        String code,
        String name,
        String dataType,
        Boolean nullable,
        Integer ordinal,
        String rawType
) {
    public static FieldSummary from(DataField field) {
        return new FieldSummary(
                field.getId(),
                field.getProjectId(),
                field.getDatasetId(),
                field.getSchemaSnapshotId(),
                field.getCode(),
                field.getName(),
                field.getDataType(),
                field.getNullable(),
                field.getOrdinal(),
                field.getRawType()
        );
    }
}
