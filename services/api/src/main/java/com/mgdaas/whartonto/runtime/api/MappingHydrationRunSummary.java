package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.FunnelRun;

import java.util.UUID;

public record MappingHydrationRunSummary(
        UUID id,
        UUID mappingId,
        UUID objectTypeId,
        DatasetVersionSummary datasetVersion,
        FunnelRunSummary latestFunnelRun,
        UUID createdBy,
        String createdByDisplayName
) {
    public static MappingHydrationRunSummary from(
            UUID mappingId,
            UUID objectTypeId,
            DatasetVersion version,
            FunnelRun latestFunnelRun,
            String creatorName
    ) {
        return new MappingHydrationRunSummary(
                version.getId(), mappingId, objectTypeId,
                DatasetVersionSummary.from(version),
                latestFunnelRun == null ? null : FunnelRunSummary.from(latestFunnelRun),
                version.getCreatedBy(), creatorName
        );
    }
}
