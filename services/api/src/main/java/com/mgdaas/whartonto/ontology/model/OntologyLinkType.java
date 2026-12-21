package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyLinkType {
    private UUID id;
    private UUID projectId;
    private String code;
    private String name;
    private String description;
    private UUID sourceObjectTypeId;
    private UUID targetObjectTypeId;
    private String cardinality;
    private String ruleJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public OntologyLinkType() {
    }

    public OntologyLinkType(UUID id, UUID projectId, String code, String name, String description, UUID sourceObjectTypeId, UUID targetObjectTypeId, String cardinality, String ruleJson, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.sourceObjectTypeId = sourceObjectTypeId;
        this.targetObjectTypeId = targetObjectTypeId;
        this.cardinality = cardinality;
        this.ruleJson = ruleJson;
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
    public UUID getSourceObjectTypeId() { return sourceObjectTypeId; }
    public void setSourceObjectTypeId(UUID sourceObjectTypeId) { this.sourceObjectTypeId = sourceObjectTypeId; }
    public UUID getTargetObjectTypeId() { return targetObjectTypeId; }
    public void setTargetObjectTypeId(UUID targetObjectTypeId) { this.targetObjectTypeId = targetObjectTypeId; }
    public String getCardinality() { return cardinality; }
    public void setCardinality(String cardinality) { this.cardinality = cardinality; }
    public String getRuleJson() { return ruleJson; }
    public void setRuleJson(String ruleJson) { this.ruleJson = ruleJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}