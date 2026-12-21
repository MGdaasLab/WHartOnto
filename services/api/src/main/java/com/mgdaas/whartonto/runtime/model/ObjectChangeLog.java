package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectChangeLog {
    private UUID id;
    private UUID eventId;
    private UUID sourceRunId;
    private UUID objectRecordId;
    private long objectVersion;
    private String changeType;
    private String beforeJson;
    private String afterJson;
    private String source;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getEventId() { return eventId; }
    public void setEventId(UUID eventId) { this.eventId = eventId; }
    public UUID getSourceRunId() { return sourceRunId; }
    public void setSourceRunId(UUID sourceRunId) { this.sourceRunId = sourceRunId; }
    public UUID getObjectRecordId() { return objectRecordId; }
    public void setObjectRecordId(UUID objectRecordId) { this.objectRecordId = objectRecordId; }
    public long getObjectVersion() { return objectVersion; }
    public void setObjectVersion(long objectVersion) { this.objectVersion = objectVersion; }
    public String getChangeType() { return changeType; }
    public void setChangeType(String changeType) { this.changeType = changeType; }
    public String getBeforeJson() { return beforeJson; }
    public void setBeforeJson(String beforeJson) { this.beforeJson = beforeJson; }
    public String getAfterJson() { return afterJson; }
    public void setAfterJson(String afterJson) { this.afterJson = afterJson; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
