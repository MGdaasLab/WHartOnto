package com.mgdaas.whartonto.action.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectPropertyEdit {
    private UUID id;
    private UUID projectId;
    private UUID objectId;
    private UUID propertyId;
    private String propertyCode;
    private UUID actionRunId;
    private String valueJson;
    private String status;
    private long appliedObjectVersion;
    private LocalDateTime createdAt;
    private LocalDateTime revertedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectId() { return objectId; }
    public void setObjectId(UUID objectId) { this.objectId = objectId; }
    public UUID getPropertyId() { return propertyId; }
    public void setPropertyId(UUID propertyId) { this.propertyId = propertyId; }
    public String getPropertyCode() { return propertyCode; }
    public void setPropertyCode(String propertyCode) { this.propertyCode = propertyCode; }
    public UUID getActionRunId() { return actionRunId; }
    public void setActionRunId(UUID actionRunId) { this.actionRunId = actionRunId; }
    public String getValueJson() { return valueJson; }
    public void setValueJson(String valueJson) { this.valueJson = valueJson; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public long getAppliedObjectVersion() { return appliedObjectVersion; }
    public void setAppliedObjectVersion(long appliedObjectVersion) { this.appliedObjectVersion = appliedObjectVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getRevertedAt() { return revertedAt; }
    public void setRevertedAt(LocalDateTime revertedAt) { this.revertedAt = revertedAt; }
}
