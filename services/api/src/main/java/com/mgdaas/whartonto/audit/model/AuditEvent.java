package com.mgdaas.whartonto.audit.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class AuditEvent {
    private UUID id;
    private UUID projectId;
    private UUID actorId;
    private String actorDisplayName;
    private String eventType;
    private String resourceType;
    private String resourceId;
    private String payloadJson;
    private LocalDateTime createdAt;

    public AuditEvent() {
    }

    public AuditEvent(UUID id, UUID projectId, UUID actorId, String eventType, String resourceType, String resourceId, String payloadJson, LocalDateTime createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.actorId = actorId;
        this.eventType = eventType;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.payloadJson = payloadJson;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getActorId() { return actorId; }
    public void setActorId(UUID actorId) { this.actorId = actorId; }
    public String getActorDisplayName() { return actorDisplayName; }
    public void setActorDisplayName(String actorDisplayName) { this.actorDisplayName = actorDisplayName; }
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    public String getResourceType() { return resourceType; }
    public void setResourceType(String resourceType) { this.resourceType = resourceType; }
    public String getResourceId() { return resourceId; }
    public void setResourceId(String resourceId) { this.resourceId = resourceId; }
    public String getPayloadJson() { return payloadJson; }
    public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
