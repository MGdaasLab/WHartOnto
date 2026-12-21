package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class FunnelLinkCandidate {
    private UUID id;
    private UUID funnelRunId;
    private UUID linkMappingId;
    private String sourcePrimaryKey;
    private String targetPrimaryKey;
    private long sourceRowNumber;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getFunnelRunId() { return funnelRunId; }
    public void setFunnelRunId(UUID funnelRunId) { this.funnelRunId = funnelRunId; }
    public UUID getLinkMappingId() { return linkMappingId; }
    public void setLinkMappingId(UUID linkMappingId) { this.linkMappingId = linkMappingId; }
    public String getSourcePrimaryKey() { return sourcePrimaryKey; }
    public void setSourcePrimaryKey(String sourcePrimaryKey) { this.sourcePrimaryKey = sourcePrimaryKey; }
    public String getTargetPrimaryKey() { return targetPrimaryKey; }
    public void setTargetPrimaryKey(String targetPrimaryKey) { this.targetPrimaryKey = targetPrimaryKey; }
    public long getSourceRowNumber() { return sourceRowNumber; }
    public void setSourceRowNumber(long sourceRowNumber) { this.sourceRowNumber = sourceRowNumber; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
