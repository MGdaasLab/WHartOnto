package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyObjectType {
    private UUID id;
    private UUID projectId;
    private String code;
    private String name;
    private String description;
    private String primaryKeyProperty;
    private String status;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public OntologyObjectType() {
    }

    public OntologyObjectType(UUID id, UUID projectId, String code, String name, String description, String primaryKeyProperty, String status, UUID createdBy, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.primaryKeyProperty = primaryKeyProperty;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getPrimaryKeyProperty() { return primaryKeyProperty; }
    public void setPrimaryKeyProperty(String primaryKeyProperty) { this.primaryKeyProperty = primaryKeyProperty; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
