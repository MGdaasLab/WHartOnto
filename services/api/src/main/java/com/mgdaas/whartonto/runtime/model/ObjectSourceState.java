package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectSourceState {
    private UUID id;
    private UUID projectId;
    private UUID objectRecordId;
    private UUID mappingId;
    private String sourcePrimaryKey;
    private String propertiesJson;
    private UUID sourceVersion;
    private UUID sourceRunId;
    private int sourcePriority;
    private String conflictPolicy;
    private LocalDateTime lastSeenAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectRecordId() { return objectRecordId; }
    public void setObjectRecordId(UUID objectRecordId) { this.objectRecordId = objectRecordId; }
    public UUID getMappingId() { return mappingId; }
    public void setMappingId(UUID mappingId) { this.mappingId = mappingId; }
    public String getSourcePrimaryKey() { return sourcePrimaryKey; }
    public void setSourcePrimaryKey(String sourcePrimaryKey) { this.sourcePrimaryKey = sourcePrimaryKey; }
    public String getPropertiesJson() { return propertiesJson; }
    public void setPropertiesJson(String propertiesJson) { this.propertiesJson = propertiesJson; }
    public UUID getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(UUID sourceVersion) { this.sourceVersion = sourceVersion; }
    public UUID getSourceRunId() { return sourceRunId; }
    public void setSourceRunId(UUID sourceRunId) { this.sourceRunId = sourceRunId; }
    public int getSourcePriority() { return sourcePriority; }
    public void setSourcePriority(int sourcePriority) { this.sourcePriority = sourcePriority; }
    public String getConflictPolicy() { return conflictPolicy; }
    public void setConflictPolicy(String conflictPolicy) { this.conflictPolicy = conflictPolicy; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
