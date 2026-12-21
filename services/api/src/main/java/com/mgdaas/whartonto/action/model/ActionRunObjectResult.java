package com.mgdaas.whartonto.action.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ActionRunObjectResult {
    private UUID id;
    private UUID projectId;
    private UUID actionRunId;
    private UUID objectId;
    private String status;
    private String errorCode;
    private String errorMessage;
    private int appliedEditCount;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getActionRunId() { return actionRunId; }
    public void setActionRunId(UUID actionRunId) { this.actionRunId = actionRunId; }
    public UUID getObjectId() { return objectId; }
    public void setObjectId(UUID objectId) { this.objectId = objectId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public int getAppliedEditCount() { return appliedEditCount; }
    public void setAppliedEditCount(int appliedEditCount) { this.appliedEditCount = appliedEditCount; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
