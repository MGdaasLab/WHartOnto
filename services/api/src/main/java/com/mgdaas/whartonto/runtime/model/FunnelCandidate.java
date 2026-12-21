package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class FunnelCandidate {
    private UUID id;
    private UUID funnelRunId;
    private String primaryKey;
    private String propertiesJson;
    private String contentHash;
    private String operation = "UPSERT";
    private long sourceRowNumber;
    private LocalDateTime createdAt;

    public FunnelCandidate() {
    }

    public FunnelCandidate(UUID id, UUID funnelRunId, String primaryKey, String propertiesJson, String contentHash, long sourceRowNumber, LocalDateTime createdAt) {
        this.id = id;
        this.funnelRunId = funnelRunId;
        this.primaryKey = primaryKey;
        this.propertiesJson = propertiesJson;
        this.contentHash = contentHash;
        this.sourceRowNumber = sourceRowNumber;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getFunnelRunId() { return funnelRunId; }
    public void setFunnelRunId(UUID funnelRunId) { this.funnelRunId = funnelRunId; }
    public String getPrimaryKey() { return primaryKey; }
    public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
    public String getPropertiesJson() { return propertiesJson; }
    public void setPropertiesJson(String propertiesJson) { this.propertiesJson = propertiesJson; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public String getOperation() { return operation; }
    public void setOperation(String operation) { this.operation = operation; }
    public long getSourceRowNumber() { return sourceRowNumber; }
    public void setSourceRowNumber(long sourceRowNumber) { this.sourceRowNumber = sourceRowNumber; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
