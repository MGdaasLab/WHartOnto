package com.mgdaas.whartonto.authz.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class MemberMarkingClearance {
    private UUID id;
    private UUID projectId;
    private UUID userId;
    private UUID markingId;
    private UUID grantedBy;
    private LocalDateTime grantedAt;
    private String reason;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getMarkingId() { return markingId; }
    public void setMarkingId(UUID markingId) { this.markingId = markingId; }
    public UUID getGrantedBy() { return grantedBy; }
    public void setGrantedBy(UUID grantedBy) { this.grantedBy = grantedBy; }
    public LocalDateTime getGrantedAt() { return grantedAt; }
    public void setGrantedAt(LocalDateTime grantedAt) { this.grantedAt = grantedAt; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}
