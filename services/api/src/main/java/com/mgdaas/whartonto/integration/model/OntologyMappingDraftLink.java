package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyMappingDraftLink {
    private UUID id;
    private UUID projectId;
    private UUID draftId;
    private UUID linkTypeId;
    private UUID sourceFieldId;
    private String direction;
    private UUID referencedObjectTypeId;
    private UUID referencedIdentityPropertyId;
    private String orphanPolicy;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDraftId() { return draftId; }
    public void setDraftId(UUID draftId) { this.draftId = draftId; }
    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public UUID getSourceFieldId() { return sourceFieldId; }
    public void setSourceFieldId(UUID sourceFieldId) { this.sourceFieldId = sourceFieldId; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public UUID getReferencedObjectTypeId() { return referencedObjectTypeId; }
    public void setReferencedObjectTypeId(UUID value) { this.referencedObjectTypeId = value; }
    public UUID getReferencedIdentityPropertyId() { return referencedIdentityPropertyId; }
    public void setReferencedIdentityPropertyId(UUID value) { this.referencedIdentityPropertyId = value; }
    public String getOrphanPolicy() { return orphanPolicy; }
    public void setOrphanPolicy(String orphanPolicy) { this.orphanPolicy = orphanPolicy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
