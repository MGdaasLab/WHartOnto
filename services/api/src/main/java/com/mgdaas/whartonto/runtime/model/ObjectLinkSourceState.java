package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectLinkSourceState {
    private UUID id;
    private UUID projectId;
    private UUID objectLinkId;
    private UUID linkMappingId;
    private String sourcePrimaryKey;
    private String targetPrimaryKey;
    private UUID sourceVersion;
    private UUID sourceRunId;
    private LocalDateTime lastSeenAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectLinkId() { return objectLinkId; }
    public void setObjectLinkId(UUID objectLinkId) { this.objectLinkId = objectLinkId; }
    public UUID getLinkMappingId() { return linkMappingId; }
    public void setLinkMappingId(UUID linkMappingId) { this.linkMappingId = linkMappingId; }
    public String getSourcePrimaryKey() { return sourcePrimaryKey; }
    public void setSourcePrimaryKey(String sourcePrimaryKey) { this.sourcePrimaryKey = sourcePrimaryKey; }
    public String getTargetPrimaryKey() { return targetPrimaryKey; }
    public void setTargetPrimaryKey(String targetPrimaryKey) { this.targetPrimaryKey = targetPrimaryKey; }
    public UUID getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(UUID sourceVersion) { this.sourceVersion = sourceVersion; }
    public UUID getSourceRunId() { return sourceRunId; }
    public void setSourceRunId(UUID sourceRunId) { this.sourceRunId = sourceRunId; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
