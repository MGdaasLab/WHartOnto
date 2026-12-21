package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyMappingField {
    private UUID id;
    private UUID projectId;
    private UUID mappingId;
    private UUID sourceFieldId;
    private UUID targetPropertyId;
    private String fieldRole;
    private String transformExpression;
    private LocalDateTime createdAt;

    public OntologyMappingField() {
    }

    public OntologyMappingField(
            UUID id,
            UUID projectId,
            UUID mappingId,
            UUID sourceFieldId,
            UUID targetPropertyId,
            String fieldRole,
            String transformExpression,
            LocalDateTime createdAt
    ) {
        this.id = id;
        this.projectId = projectId;
        this.mappingId = mappingId;
        this.sourceFieldId = sourceFieldId;
        this.targetPropertyId = targetPropertyId;
        this.fieldRole = fieldRole;
        this.transformExpression = transformExpression;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getMappingId() { return mappingId; }
    public void setMappingId(UUID mappingId) { this.mappingId = mappingId; }
    public UUID getSourceFieldId() { return sourceFieldId; }
    public void setSourceFieldId(UUID sourceFieldId) { this.sourceFieldId = sourceFieldId; }
    public UUID getTargetPropertyId() { return targetPropertyId; }
    public void setTargetPropertyId(UUID targetPropertyId) { this.targetPropertyId = targetPropertyId; }
    public String getFieldRole() { return fieldRole; }
    public void setFieldRole(String fieldRole) { this.fieldRole = fieldRole; }
    public String getTransformExpression() { return transformExpression; }
    public void setTransformExpression(String transformExpression) { this.transformExpression = transformExpression; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
