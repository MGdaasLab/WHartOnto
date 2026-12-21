package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectLink {
    private UUID id;
    private UUID projectId;
    private UUID linkTypeId;
    private UUID sourceObjectId;
    private UUID targetObjectId;
    private UUID linkMappingId;
    private UUID sourceVersion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public UUID getSourceObjectId() { return sourceObjectId; }
    public void setSourceObjectId(UUID sourceObjectId) { this.sourceObjectId = sourceObjectId; }
    public UUID getTargetObjectId() { return targetObjectId; }
    public void setTargetObjectId(UUID targetObjectId) { this.targetObjectId = targetObjectId; }
    public UUID getLinkMappingId() { return linkMappingId; }
    public void setLinkMappingId(UUID linkMappingId) { this.linkMappingId = linkMappingId; }
    public UUID getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(UUID sourceVersion) { this.sourceVersion = sourceVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
