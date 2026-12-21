package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class FunnelRun {
    private UUID id;
    private UUID projectId;
    private UUID datasetVersionId;
    private UUID mappingId;
    private UUID objectTypeId;
    private UUID ontologyVersionId;
    private FunnelRunStatus status;
    private Integer activeSlot;
    private int attemptNo;
    private LocalDateTime heartbeatAt;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    private long readCount;
    private long validCount;
    private long rejectedCount;
    private long createdCount;
    private long updatedCount;
    private long deletedCount;
    private long unchangedCount;
    private long linkCandidateCount;
    private long linkCreatedCount;
    private long linkDeletedCount;
    private long linkPendingCount;
    private long publishedOffset;
    private String errorCode;
    private String errorSummary;
    private UUID createdBy;
    private LocalDateTime createdAt;

    public FunnelRun() {
    }

    public static FunnelRun pending(
            UUID projectId,
            UUID datasetVersionId,
            UUID mappingId,
            UUID objectTypeId,
            UUID ontologyVersionId,
            int attemptNo,
            UUID createdBy,
            LocalDateTime createdAt
    ) {
        FunnelRun run = new FunnelRun();
        run.id = UUID.randomUUID();
        run.projectId = projectId;
        run.datasetVersionId = datasetVersionId;
        run.mappingId = mappingId;
        run.objectTypeId = objectTypeId;
        run.ontologyVersionId = ontologyVersionId;
        run.status = FunnelRunStatus.PENDING;
        run.activeSlot = 1;
        run.attemptNo = attemptNo;
        run.createdBy = createdBy;
        run.createdAt = createdAt;
        return run;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDatasetVersionId() { return datasetVersionId; }
    public void setDatasetVersionId(UUID datasetVersionId) { this.datasetVersionId = datasetVersionId; }
    public UUID getMappingId() { return mappingId; }
    public void setMappingId(UUID mappingId) { this.mappingId = mappingId; }
    public UUID getObjectTypeId() { return objectTypeId; }
    public void setObjectTypeId(UUID objectTypeId) { this.objectTypeId = objectTypeId; }
    public UUID getOntologyVersionId() { return ontologyVersionId; }
    public void setOntologyVersionId(UUID ontologyVersionId) { this.ontologyVersionId = ontologyVersionId; }
    public FunnelRunStatus getStatus() { return status; }
    public void setStatus(FunnelRunStatus status) { this.status = status; }
    public Integer getActiveSlot() { return activeSlot; }
    public void setActiveSlot(Integer activeSlot) { this.activeSlot = activeSlot; }
    public int getAttemptNo() { return attemptNo; }
    public void setAttemptNo(int attemptNo) { this.attemptNo = attemptNo; }
    public LocalDateTime getHeartbeatAt() { return heartbeatAt; }
    public void setHeartbeatAt(LocalDateTime heartbeatAt) { this.heartbeatAt = heartbeatAt; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }
    public long getReadCount() { return readCount; }
    public void setReadCount(long readCount) { this.readCount = readCount; }
    public long getValidCount() { return validCount; }
    public void setValidCount(long validCount) { this.validCount = validCount; }
    public long getRejectedCount() { return rejectedCount; }
    public void setRejectedCount(long rejectedCount) { this.rejectedCount = rejectedCount; }
    public long getCreatedCount() { return createdCount; }
    public void setCreatedCount(long createdCount) { this.createdCount = createdCount; }
    public long getUpdatedCount() { return updatedCount; }
    public void setUpdatedCount(long updatedCount) { this.updatedCount = updatedCount; }
    public long getDeletedCount() { return deletedCount; }
    public void setDeletedCount(long deletedCount) { this.deletedCount = deletedCount; }
    public long getUnchangedCount() { return unchangedCount; }
    public void setUnchangedCount(long unchangedCount) { this.unchangedCount = unchangedCount; }
    public long getLinkCandidateCount() { return linkCandidateCount; }
    public void setLinkCandidateCount(long linkCandidateCount) { this.linkCandidateCount = linkCandidateCount; }
    public long getLinkCreatedCount() { return linkCreatedCount; }
    public void setLinkCreatedCount(long linkCreatedCount) { this.linkCreatedCount = linkCreatedCount; }
    public long getLinkDeletedCount() { return linkDeletedCount; }
    public void setLinkDeletedCount(long linkDeletedCount) { this.linkDeletedCount = linkDeletedCount; }
    public long getLinkPendingCount() { return linkPendingCount; }
    public void setLinkPendingCount(long linkPendingCount) { this.linkPendingCount = linkPendingCount; }
    public long getPublishedOffset() { return publishedOffset; }
    public void setPublishedOffset(long publishedOffset) { this.publishedOffset = publishedOffset; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
