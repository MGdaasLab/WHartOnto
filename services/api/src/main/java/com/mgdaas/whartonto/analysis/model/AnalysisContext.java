package com.mgdaas.whartonto.analysis.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class AnalysisContext {
    private UUID id;
    private UUID projectId;
    private String sourceType;
    private UUID objectSetId;
    private String queryJson;
    private UUID objectTypeId;
    private String summaryJson;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime expiresAt;
    private LocalDateTime consumedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    public UUID getObjectSetId() { return objectSetId; }
    public void setObjectSetId(UUID objectSetId) { this.objectSetId = objectSetId; }
    public String getQueryJson() { return queryJson; }
    public void setQueryJson(String queryJson) { this.queryJson = queryJson; }
    public UUID getObjectTypeId() { return objectTypeId; }
    public void setObjectTypeId(UUID objectTypeId) { this.objectTypeId = objectTypeId; }
    public String getSummaryJson() { return summaryJson; }
    public void setSummaryJson(String summaryJson) { this.summaryJson = summaryJson; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public LocalDateTime getConsumedAt() { return consumedAt; }
    public void setConsumedAt(LocalDateTime consumedAt) { this.consumedAt = consumedAt; }
}
