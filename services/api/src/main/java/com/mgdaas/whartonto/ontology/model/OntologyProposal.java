package com.mgdaas.whartonto.ontology.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class OntologyProposal {
    private UUID id;
    private UUID projectId;
    private String title;
    private String description;
    private String status;
    private String diffJson;
    private UUID branchId;
    private String targetBranch;
    private int baseVersionNo;
    private UUID authorId;
    private UUID reviewerId;
    private LocalDateTime submittedAt;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public OntologyProposal() {
    }

    public OntologyProposal(UUID id, UUID projectId, String title, String description, String status, String diffJson, UUID authorId, UUID reviewerId, LocalDateTime submittedAt, LocalDateTime reviewedAt, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, projectId, title, description, status, diffJson, null, "main", 0, authorId, reviewerId, submittedAt, reviewedAt, createdAt, updatedAt);
    }

    public OntologyProposal(UUID id, UUID projectId, String title, String description, String status, String diffJson, UUID branchId, String targetBranch, int baseVersionNo, UUID authorId, UUID reviewerId, LocalDateTime submittedAt, LocalDateTime reviewedAt, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.title = title;
        this.description = description;
        this.status = status;
        this.diffJson = diffJson;
        this.branchId = branchId;
        this.targetBranch = targetBranch;
        this.baseVersionNo = baseVersionNo;
        this.authorId = authorId;
        this.reviewerId = reviewerId;
        this.submittedAt = submittedAt;
        this.reviewedAt = reviewedAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDiffJson() { return diffJson; }
    public void setDiffJson(String diffJson) { this.diffJson = diffJson; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public String getTargetBranch() { return targetBranch; }
    public void setTargetBranch(String targetBranch) { this.targetBranch = targetBranch; }
    public int getBaseVersionNo() { return baseVersionNo; }
    public void setBaseVersionNo(int baseVersionNo) { this.baseVersionNo = baseVersionNo; }
    public UUID getAuthorId() { return authorId; }
    public void setAuthorId(UUID authorId) { this.authorId = authorId; }
    public UUID getReviewerId() { return reviewerId; }
    public void setReviewerId(UUID reviewerId) { this.reviewerId = reviewerId; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
