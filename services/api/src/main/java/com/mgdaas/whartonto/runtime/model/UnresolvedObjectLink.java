package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class UnresolvedObjectLink {
    private UUID id;
    private UUID projectId;
    private UUID linkMappingId;
    private UUID linkTypeId;
    private UUID sourceObjectTypeId;
    private String sourcePrimaryKey;
    private UUID targetObjectTypeId;
    private String targetPrimaryKey;
    private UUID sourceVersion;
    private UUID sourceRunId;
    private String status;
    private int attemptCount;
    private LocalDateTime nextRetryAt;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime resolvedAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getLinkMappingId() { return linkMappingId; }
    public void setLinkMappingId(UUID linkMappingId) { this.linkMappingId = linkMappingId; }
    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public UUID getSourceObjectTypeId() { return sourceObjectTypeId; }
    public void setSourceObjectTypeId(UUID sourceObjectTypeId) { this.sourceObjectTypeId = sourceObjectTypeId; }
    public String getSourcePrimaryKey() { return sourcePrimaryKey; }
    public void setSourcePrimaryKey(String sourcePrimaryKey) { this.sourcePrimaryKey = sourcePrimaryKey; }
    public UUID getTargetObjectTypeId() { return targetObjectTypeId; }
    public void setTargetObjectTypeId(UUID targetObjectTypeId) { this.targetObjectTypeId = targetObjectTypeId; }
    public String getTargetPrimaryKey() { return targetPrimaryKey; }
    public void setTargetPrimaryKey(String targetPrimaryKey) { this.targetPrimaryKey = targetPrimaryKey; }
    public UUID getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(UUID sourceVersion) { this.sourceVersion = sourceVersion; }
    public UUID getSourceRunId() { return sourceRunId; }
    public void setSourceRunId(UUID sourceRunId) { this.sourceRunId = sourceRunId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getAttemptCount() { return attemptCount; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }
    public LocalDateTime getNextRetryAt() { return nextRetryAt; }
    public void setNextRetryAt(LocalDateTime nextRetryAt) { this.nextRetryAt = nextRetryAt; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
