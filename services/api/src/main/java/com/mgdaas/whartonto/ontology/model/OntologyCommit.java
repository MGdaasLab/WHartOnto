package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyCommit {
    private UUID id;
    private UUID projectId;
    private UUID branchId;
    private int commitNo;
    private String title;
    private String description;
    private String diffJson;
    private UUID createdBy;
    private LocalDateTime createdAt;

    public OntologyCommit() {
    }

    public OntologyCommit(UUID id, UUID projectId, UUID branchId, int commitNo, String title, String description, String diffJson, UUID createdBy, LocalDateTime createdAt) {
        this.id = id;
        this.projectId = projectId;
        this.branchId = branchId;
        this.commitNo = commitNo;
        this.title = title;
        this.description = description;
        this.diffJson = diffJson;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public int getCommitNo() { return commitNo; }
    public void setCommitNo(int commitNo) { this.commitNo = commitNo; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getDiffJson() { return diffJson; }
    public void setDiffJson(String diffJson) { this.diffJson = diffJson; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
