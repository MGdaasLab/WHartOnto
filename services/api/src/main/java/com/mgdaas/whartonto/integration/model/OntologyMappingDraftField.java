package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyMappingDraftField {
    private UUID id;
    private UUID projectId;
    private UUID draftId;
    private UUID sourceFieldId;
    private UUID targetPropertyId;
    private String fieldRole;
    private String transformExpression;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDraftId() { return draftId; }
    public void setDraftId(UUID draftId) { this.draftId = draftId; }
    public UUID getSourceFieldId() { return sourceFieldId; }
    public void setSourceFieldId(UUID sourceFieldId) { this.sourceFieldId = sourceFieldId; }
    public UUID getTargetPropertyId() { return targetPropertyId; }
    public void setTargetPropertyId(UUID targetPropertyId) { this.targetPropertyId = targetPropertyId; }
    public String getFieldRole() { return fieldRole; }
    public void setFieldRole(String fieldRole) { this.fieldRole = fieldRole; }
    public String getTransformExpression() { return transformExpression; }
    public void setTransformExpression(String value) { this.transformExpression = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
