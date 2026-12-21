package com.mgdaas.whartonto.runtime.search;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectSearchOutboxEvent {
    private UUID id;
    private UUID projectId;
    private UUID objectRecordId;
    private long objectVersion;
    private String operation;
    private int attemptCount;
    private LocalDateTime nextRetryAt;
    private LocalDateTime processedAt;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectRecordId() { return objectRecordId; }
    public void setObjectRecordId(UUID objectRecordId) { this.objectRecordId = objectRecordId; }
    public long getObjectVersion() { return objectVersion; }
    public void setObjectVersion(long objectVersion) { this.objectVersion = objectVersion; }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; }
    public int getAttemptCount() { return attemptCount; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }
    public LocalDateTime getNextRetryAt() { return nextRetryAt; }
    public void setNextRetryAt(LocalDateTime nextRetryAt) { this.nextRetryAt = nextRetryAt; }
    public LocalDateTime getProcessedAt() { return processedAt; }
    public void setProcessedAt(LocalDateTime processedAt) { this.processedAt = processedAt; }
    public String getLastError() { return lastError; }
    public void setLastError(String lastError) { this.lastError = lastError; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
