package com.mgdaas.whartonto.integration.api;

import java.util.List;
import java.util.UUID;

public record SchemaDiscoveryResponse(
        UUID snapshotId,
        List<DatasetSummary> datasets,
        List<StrandedMappingSummary> strandedMappings
) {
    public SchemaDiscoveryResponse(UUID snapshotId, List<DatasetSummary> datasets) {
        this(snapshotId, datasets, List.of());
    }
}
