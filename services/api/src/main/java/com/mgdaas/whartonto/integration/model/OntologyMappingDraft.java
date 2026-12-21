package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyMappingDraft {
    private UUID id;
    private UUID projectId;
    private UUID mappingId;
    private UUID schemaSnapshotId;
    private String name;
    private UUID operationFieldId;
    private String missingRowPolicy = "RETAIN";
    private int sourcePriority;
    private String conflictPolicy = "PRIORITY";
    private UUID rebasedFromSchemaSnapshotId;
    private String rebaseWarningsJson = "[]";
    private LocalDateTime baseMappingUpdatedAt;
    private UUID createdBy;
    private UUID updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getMappingId() { return mappingId; }
    public void setMappingId(UUID mappingId) { this.mappingId = mappingId; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public void setSchemaSnapshotId(UUID schemaSnapshotId) { this.schemaSnapshotId = schemaSnapshotId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public UUID getOperationFieldId() { return operationFieldId; }
    public void setOperationFieldId(UUID operationFieldId) { this.operationFieldId = operationFieldId; }
    public String getMissingRowPolicy() { return missingRowPolicy; }
    public void setMissingRowPolicy(String missingRowPolicy) { this.missingRowPolicy = missingRowPolicy; }
    public int getSourcePriority() { return sourcePriority; }
    public void setSourcePriority(int sourcePriority) { this.sourcePriority = sourcePriority; }
    public String getConflictPolicy() { return conflictPolicy; }
    public void setConflictPolicy(String conflictPolicy) { this.conflictPolicy = conflictPolicy; }
    public UUID getRebasedFromSchemaSnapshotId() { return rebasedFromSchemaSnapshotId; }
    public void setRebasedFromSchemaSnapshotId(UUID value) { this.rebasedFromSchemaSnapshotId = value; }
    public String getRebaseWarningsJson() { return rebaseWarningsJson; }
    public void setRebaseWarningsJson(String value) { this.rebaseWarningsJson = value; }
    public LocalDateTime getBaseMappingUpdatedAt() { return baseMappingUpdatedAt; }
    public void setBaseMappingUpdatedAt(LocalDateTime value) { this.baseMappingUpdatedAt = value; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(UUID updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
