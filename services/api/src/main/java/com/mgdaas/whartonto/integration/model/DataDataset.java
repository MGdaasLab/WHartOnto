package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DataDataset {
    private UUID id;
    private UUID projectId;
    private UUID dataSourceId;
    private UUID schemaSnapshotId;
    private String code;
    private String name;
    private String datasetType;
    private String externalName;
    private String locatorJson;
    private SyncMode syncMode;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public DataDataset() {
    }

    public DataDataset(UUID id, UUID projectId, UUID dataSourceId, UUID schemaSnapshotId, String code, String name, String datasetType, String externalName, SyncMode syncMode, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, projectId, dataSourceId, schemaSnapshotId, code, name, datasetType, externalName, "{}", syncMode, createdAt, updatedAt);
    }

    public DataDataset(UUID id, UUID projectId, UUID dataSourceId, UUID schemaSnapshotId, String code, String name, String datasetType, String externalName, String locatorJson, SyncMode syncMode, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.dataSourceId = dataSourceId;
        this.schemaSnapshotId = schemaSnapshotId;
        this.code = code;
        this.name = name;
        this.datasetType = datasetType;
        this.externalName = externalName;
        this.locatorJson = locatorJson;
        this.syncMode = syncMode;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDataSourceId() { return dataSourceId; }
    public void setDataSourceId(UUID dataSourceId) { this.dataSourceId = dataSourceId; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public void setSchemaSnapshotId(UUID schemaSnapshotId) { this.schemaSnapshotId = schemaSnapshotId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDatasetType() { return datasetType; }
    public void setDatasetType(String datasetType) { this.datasetType = datasetType; }
    public String getExternalName() { return externalName; }
    public void setExternalName(String externalName) { this.externalName = externalName; }
    public String getLocatorJson() { return locatorJson; }
    public void setLocatorJson(String locatorJson) { this.locatorJson = locatorJson; }
    public SyncMode getSyncMode() { return syncMode; }
    public void setSyncMode(SyncMode syncMode) { this.syncMode = syncMode; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
