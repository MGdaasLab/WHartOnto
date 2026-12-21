package com.mgdaas.whartonto.action.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ActionType {
    private UUID id;
    private UUID projectId;
    private String code;
    private String name;
    private String description;
    private UUID targetObjectTypeId;
    private String status;
    private String parametersSchemaJson;
    private String propertyRulesJson;
    private String preconditionsJson;
    private String sideEffectsJson;
    private long version;
    private UUID createdBy;
    private UUID updatedBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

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
    public UUID getTargetObjectTypeId() { return targetObjectTypeId; }
    public void setTargetObjectTypeId(UUID targetObjectTypeId) { this.targetObjectTypeId = targetObjectTypeId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getParametersSchemaJson() { return parametersSchemaJson; }
    public void setParametersSchemaJson(String parametersSchemaJson) { this.parametersSchemaJson = parametersSchemaJson; }
    public String getPropertyRulesJson() { return propertyRulesJson; }
    public void setPropertyRulesJson(String propertyRulesJson) { this.propertyRulesJson = propertyRulesJson; }
    public String getPreconditionsJson() { return preconditionsJson; }
    public void setPreconditionsJson(String preconditionsJson) { this.preconditionsJson = preconditionsJson; }
    public String getSideEffectsJson() { return sideEffectsJson; }
    public void setSideEffectsJson(String sideEffectsJson) { this.sideEffectsJson = sideEffectsJson; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(UUID updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
