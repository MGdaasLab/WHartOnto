package com.mgdaas.whartonto.authz.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class MemberDataGrant {
    private UUID id;
    private UUID projectId;
    private UUID userId;
    private UUID objectTypeId;
    private UUID propertyId;
    private UUID actionTypeId;
    private String grantType;
    private String reason;
    private UUID createdBy;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getObjectTypeId() { return objectTypeId; }
    public void setObjectTypeId(UUID objectTypeId) { this.objectTypeId = objectTypeId; }
    public UUID getPropertyId() { return propertyId; }
    public void setPropertyId(UUID propertyId) { this.propertyId = propertyId; }
    public UUID getActionTypeId() { return actionTypeId; }
    public void setActionTypeId(UUID actionTypeId) { this.actionTypeId = actionTypeId; }
    public String getGrantType() { return grantType; }
    public void setGrantType(String grantType) { this.grantType = grantType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
