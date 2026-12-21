package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DatasetVersion {
    private UUID id;
    private UUID projectId;
    private UUID datasetId;
    private long versionNo;
    private UUID schemaSnapshotId;
    private DatasetVersionStatus status;
    private Integer activeSlot;
    private String dataLocatorJson;
    private DatasetBatchMode batchMode = DatasetBatchMode.FULL_SNAPSHOT;
    private UUID predecessorVersionId;
    private String watermarkJson = "{}";
    private Long reportedRowCount;
    private long lastPublishedOffset;
    private String checksum;
    private String errorSummary;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime committedAt;
    private LocalDateTime consumedAt;
    private LocalDateTime updatedAt;

    public DatasetVersion() {
    }

    public DatasetVersion(
            UUID id,
            UUID projectId,
            UUID datasetId,
            long versionNo,
            UUID schemaSnapshotId,
            DatasetVersionStatus status,
            Integer activeSlot,
            String dataLocatorJson,
            Long reportedRowCount,
            String checksum,
            String errorSummary,
            UUID createdBy,
            LocalDateTime createdAt,
            LocalDateTime committedAt,
            LocalDateTime consumedAt,
            LocalDateTime updatedAt
    ) {
        this.id = id;
        this.projectId = projectId;
        this.datasetId = datasetId;
        this.versionNo = versionNo;
        this.schemaSnapshotId = schemaSnapshotId;
        this.status = status;
        this.activeSlot = activeSlot;
        this.dataLocatorJson = dataLocatorJson;
        this.reportedRowCount = reportedRowCount;
        this.checksum = checksum;
        this.errorSummary = errorSummary;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.committedAt = committedAt;
        this.consumedAt = consumedAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDatasetId() { return datasetId; }
    public void setDatasetId(UUID datasetId) { this.datasetId = datasetId; }
    public long getVersionNo() { return versionNo; }
    public void setVersionNo(long versionNo) { this.versionNo = versionNo; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public void setSchemaSnapshotId(UUID schemaSnapshotId) { this.schemaSnapshotId = schemaSnapshotId; }
    public DatasetVersionStatus getStatus() { return status; }
    public void setStatus(DatasetVersionStatus status) { this.status = status; }
    public Integer getActiveSlot() { return activeSlot; }
    public void setActiveSlot(Integer activeSlot) { this.activeSlot = activeSlot; }
    public String getDataLocatorJson() { return dataLocatorJson; }
    public void setDataLocatorJson(String dataLocatorJson) { this.dataLocatorJson = dataLocatorJson; }
    public DatasetBatchMode getBatchMode() { return batchMode; }
    public void setBatchMode(DatasetBatchMode batchMode) { this.batchMode = batchMode; }
    public UUID getPredecessorVersionId() { return predecessorVersionId; }
    public void setPredecessorVersionId(UUID predecessorVersionId) { this.predecessorVersionId = predecessorVersionId; }
    public String getWatermarkJson() { return watermarkJson; }
    public void setWatermarkJson(String watermarkJson) { this.watermarkJson = watermarkJson; }
    public Long getReportedRowCount() { return reportedRowCount; }
    public void setReportedRowCount(Long reportedRowCount) { this.reportedRowCount = reportedRowCount; }
    public long getLastPublishedOffset() { return lastPublishedOffset; }
    public void setLastPublishedOffset(long lastPublishedOffset) { this.lastPublishedOffset = lastPublishedOffset; }
    public String getChecksum() { return checksum; }
    public void setChecksum(String checksum) { this.checksum = checksum; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getCommittedAt() { return committedAt; }
    public void setCommittedAt(LocalDateTime committedAt) { this.committedAt = committedAt; }
    public LocalDateTime getConsumedAt() { return consumedAt; }
    public void setConsumedAt(LocalDateTime consumedAt) { this.consumedAt = consumedAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
