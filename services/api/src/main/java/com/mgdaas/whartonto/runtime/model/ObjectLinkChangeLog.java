package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectLinkChangeLog {
    private UUID id;
    private UUID eventId;
    private UUID sourceRunId;
    private UUID objectLinkId;
    private UUID linkTypeId;
    private UUID sourceObjectId;
    private UUID targetObjectId;
    private String changeType;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getEventId() { return eventId; }
    public void setEventId(UUID eventId) { this.eventId = eventId; }
    public UUID getSourceRunId() { return sourceRunId; }
    public void setSourceRunId(UUID sourceRunId) { this.sourceRunId = sourceRunId; }
    public UUID getObjectLinkId() { return objectLinkId; }
    public void setObjectLinkId(UUID objectLinkId) { this.objectLinkId = objectLinkId; }
    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public UUID getSourceObjectId() { return sourceObjectId; }
    public void setSourceObjectId(UUID sourceObjectId) { this.sourceObjectId = sourceObjectId; }
    public UUID getTargetObjectId() { return targetObjectId; }
    public void setTargetObjectId(UUID targetObjectId) { this.targetObjectId = targetObjectId; }
    public String getChangeType() { return changeType; }
    public void setChangeType(String changeType) { this.changeType = changeType; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
