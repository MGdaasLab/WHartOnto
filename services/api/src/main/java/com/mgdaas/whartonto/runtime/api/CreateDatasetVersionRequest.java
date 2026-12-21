package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateDatasetVersionRequest(
        @NotNull UUID schemaSnapshotId,
        DatasetBatchMode batchMode,
        UUID predecessorVersionId
) {
}
