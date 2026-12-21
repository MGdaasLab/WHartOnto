package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.SyncMode;

import java.util.UUID;

public record DatasetSummary(
        UUID id,
        UUID projectId,
        UUID dataSourceId,
        UUID schemaSnapshotId,
        String code,
        String name,
        String datasetType,
        String externalName,
        SyncMode syncMode
) {
    public static DatasetSummary from(DataDataset dataset) {
        return new DatasetSummary(
                dataset.getId(),
                dataset.getProjectId(),
                dataset.getDataSourceId(),
                dataset.getSchemaSnapshotId(),
                dataset.getCode(),
                dataset.getName(),
                dataset.getDatasetType(),
                dataset.getExternalName(),
                dataset.getSyncMode()
        );
    }
}
