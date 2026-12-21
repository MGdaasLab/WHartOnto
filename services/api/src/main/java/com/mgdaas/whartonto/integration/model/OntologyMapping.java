package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyMapping {
    private UUID id;
    private UUID projectId;
    private UUID datasetId;
    private UUID objectTypeId;
    private String name;
    private MappingStatus status;
    private UUID schemaSnapshotId;
    private UUID operationFieldId;
    private String missingRowPolicy = "RETAIN";
    private int sourcePriority;
    private String conflictPolicy = "PRIORITY";
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public OntologyMapping() {
    }

    public OntologyMapping(
            UUID id,
            UUID projectId,
            UUID datasetId,
            UUID objectTypeId,
            String name,
            MappingStatus status,
            UUID schemaSnapshotId,
            UUID createdBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this.id = id;
        this.projectId = projectId;
        this.datasetId = datasetId;
        this.objectTypeId = objectTypeId;
        this.name = name;
        this.status = status;
        this.schemaSnapshotId = schemaSnapshotId;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDatasetId() { return datasetId; }
    public void setDatasetId(UUID datasetId) { this.datasetId = datasetId; }
    public UUID getObjectTypeId() { return objectTypeId; }
    public void setObjectTypeId(UUID objectTypeId) { this.objectTypeId = objectTypeId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public MappingStatus getStatus() { return status; }
    public void setStatus(MappingStatus status) { this.status = status; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public void setSchemaSnapshotId(UUID schemaSnapshotId) { this.schemaSnapshotId = schemaSnapshotId; }
    public UUID getOperationFieldId() { return operationFieldId; }
    public void setOperationFieldId(UUID operationFieldId) { this.operationFieldId = operationFieldId; }
    public String getMissingRowPolicy() { return missingRowPolicy; }
    public void setMissingRowPolicy(String missingRowPolicy) { this.missingRowPolicy = missingRowPolicy; }
    public int getSourcePriority() { return sourcePriority; }
    public void setSourcePriority(int sourcePriority) { this.sourcePriority = sourcePriority; }
    public String getConflictPolicy() { return conflictPolicy; }
    public void setConflictPolicy(String conflictPolicy) { this.conflictPolicy = conflictPolicy; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
