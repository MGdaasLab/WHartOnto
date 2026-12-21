package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyBranch {
    private UUID id;
    private UUID projectId;
    private String name;
    private String description;
    private UUID baseVersionId;
    private int baseVersionNo;
    private String status;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public OntologyBranch() {
    }

    public OntologyBranch(UUID id, UUID projectId, String name, String description, UUID baseVersionId, int baseVersionNo, String status, UUID createdBy, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.name = name;
        this.description = description;
        this.baseVersionId = baseVersionId;
        this.baseVersionNo = baseVersionNo;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public UUID getBaseVersionId() { return baseVersionId; }
    public void setBaseVersionId(UUID baseVersionId) { this.baseVersionId = baseVersionId; }
    public int getBaseVersionNo() { return baseVersionNo; }
    public void setBaseVersionNo(int baseVersionNo) { this.baseVersionNo = baseVersionNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
