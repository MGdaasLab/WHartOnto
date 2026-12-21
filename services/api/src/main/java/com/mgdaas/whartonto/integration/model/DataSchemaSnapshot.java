package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DataSchemaSnapshot {
    private UUID id;
    private UUID projectId;
    private UUID dataSourceId;
    private String snapshotJson;
    private UUID createdBy;
    private LocalDateTime createdAt;

    public DataSchemaSnapshot() {
    }

    public DataSchemaSnapshot(UUID id, UUID projectId, UUID dataSourceId, String snapshotJson, UUID createdBy, LocalDateTime createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.dataSourceId = dataSourceId;
        this.snapshotJson = snapshotJson;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDataSourceId() { return dataSourceId; }
    public void setDataSourceId(UUID dataSourceId) { this.dataSourceId = dataSourceId; }
    public String getSnapshotJson() { return snapshotJson; }
    public void setSnapshotJson(String snapshotJson) { this.snapshotJson = snapshotJson; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
