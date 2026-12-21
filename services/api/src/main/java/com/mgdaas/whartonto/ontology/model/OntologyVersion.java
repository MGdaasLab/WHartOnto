package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyVersion {
    private UUID id;
    private UUID projectId;
    private int versionNo;
    private String schemaSnapshot;
    private UUID publishedBy;
    private LocalDateTime publishedAt;

    public OntologyVersion() {
    }

    public OntologyVersion(UUID id, UUID projectId, int versionNo, String schemaSnapshot, UUID publishedBy, LocalDateTime publishedAt) {
        this.id = id;
        this.projectId = projectId;
        this.versionNo = versionNo;
        this.schemaSnapshot = schemaSnapshot;
        this.publishedBy = publishedBy;
        this.publishedAt = publishedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public String getSchemaSnapshot() { return schemaSnapshot; }
    public void setSchemaSnapshot(String schemaSnapshot) { this.schemaSnapshot = schemaSnapshot; }
    public UUID getPublishedBy() { return publishedBy; }
    public void setPublishedBy(UUID publishedBy) { this.publishedBy = publishedBy; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
    public void setPublishedAt(LocalDateTime publishedAt) { this.publishedAt = publishedAt; }
}