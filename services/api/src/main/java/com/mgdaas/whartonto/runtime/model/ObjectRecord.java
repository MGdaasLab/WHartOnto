package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectRecord {
    private UUID id;
    private UUID projectId;
    private UUID objectTypeId;
    private UUID ontologyVersionId;
    private String primaryKey;
    private String baseProperties;
    private String effectiveProperties;
    private String contentHash;
    private long objectVersion;
    private UUID sourceVersion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getObjectTypeId() { return objectTypeId; }
    public void setObjectTypeId(UUID objectTypeId) { this.objectTypeId = objectTypeId; }
    public UUID getOntologyVersionId() { return ontologyVersionId; }
    public void setOntologyVersionId(UUID ontologyVersionId) { this.ontologyVersionId = ontologyVersionId; }
    public String getPrimaryKey() { return primaryKey; }
    public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
    public String getBaseProperties() { return baseProperties; }
    public void setBaseProperties(String baseProperties) { this.baseProperties = baseProperties; }
    public String getEffectiveProperties() { return effectiveProperties; }
    public void setEffectiveProperties(String effectiveProperties) { this.effectiveProperties = effectiveProperties; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public long getObjectVersion() { return objectVersion; }
    public void setObjectVersion(long objectVersion) { this.objectVersion = objectVersion; }
    public UUID getSourceVersion() { return sourceVersion; }
    public void setSourceVersion(UUID sourceVersion) { this.sourceVersion = sourceVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime deletedAt) { this.deletedAt = deletedAt; }
}
