package com.mgdaas.whartonto.authz.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectMarking {
    private UUID id;
    private UUID projectId;
    private UUID objectRecordId;
    private UUID markingId;
    private String source;
    private UUID markingRuleId;
    private String grantedReason;
    private UUID createdBy;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectRecordId() { return objectRecordId; }
    public void setObjectRecordId(UUID objectRecordId) { this.objectRecordId = objectRecordId; }
    public UUID getMarkingId() { return markingId; }
    public void setMarkingId(UUID markingId) { this.markingId = markingId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public UUID getMarkingRuleId() { return markingRuleId; }
    public void setMarkingRuleId(UUID markingRuleId) { this.markingRuleId = markingRuleId; }
    public String getGrantedReason() { return grantedReason; }
    public void setGrantedReason(String grantedReason) { this.grantedReason = grantedReason; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
