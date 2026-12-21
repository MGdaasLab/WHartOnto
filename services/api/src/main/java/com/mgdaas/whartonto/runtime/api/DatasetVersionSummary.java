package com.mgdaas.whartonto.runtime.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersionStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record DatasetVersionSummary(
        UUID id,
        UUID projectId,
        UUID datasetId,
        long versionNo,
        UUID schemaSnapshotId,
        DatasetVersionStatus status,
        DatasetBatchMode batchMode,
        UUID predecessorVersionId,
        JsonNode watermark,
        Long reportedRowCount,
        String checksum,
        String errorSummary,
        UUID createdBy,
        LocalDateTime createdAt,
        LocalDateTime committedAt,
        LocalDateTime consumedAt,
        LocalDateTime updatedAt
) {
    public static DatasetVersionSummary from(DatasetVersion version) {
        return new DatasetVersionSummary(
                version.getId(),
                version.getProjectId(),
                version.getDatasetId(),
                version.getVersionNo(),
                version.getSchemaSnapshotId(),
                version.getStatus(),
                version.getBatchMode(),
                version.getPredecessorVersionId(),
                parseWatermark(version.getWatermarkJson()),
                version.getReportedRowCount(),
                version.getChecksum(),
                version.getErrorSummary(),
                version.getCreatedBy(),
                version.getCreatedAt(),
                version.getCommittedAt(),
                version.getConsumedAt(),
                version.getUpdatedAt()
        );
    }

    private static JsonNode parseWatermark(String value) {
        if (value == null || value.isBlank()) {
            return JsonNodeFactory.instance.objectNode();
        }
        try {
            return new ObjectMapper().readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored dataset watermark is invalid", exception);
        }
    }
}
