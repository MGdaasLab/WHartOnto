package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.FunnelRunStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record FunnelRunSummary(
        UUID id,
        UUID projectId,
        UUID datasetVersionId,
        UUID mappingId,
        UUID objectTypeId,
        UUID ontologyVersionId,
        FunnelRunStatus status,
        int attemptNo,
        long readCount,
        long validCount,
        long rejectedCount,
        long createdCount,
        long updatedCount,
        long deletedCount,
        long unchangedCount,
        long linkCandidateCount,
        long linkCreatedCount,
        long linkDeletedCount,
        long linkPendingCount,
        long publishedOffset,
        String errorCode,
        String errorSummary,
        UUID createdBy,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime finishedAt
) {
    public static FunnelRunSummary from(FunnelRun run) {
        return new FunnelRunSummary(
                run.getId(), run.getProjectId(), run.getDatasetVersionId(), run.getMappingId(),
                run.getObjectTypeId(), run.getOntologyVersionId(), run.getStatus(), run.getAttemptNo(),
                run.getReadCount(), run.getValidCount(), run.getRejectedCount(), run.getCreatedCount(),
                run.getUpdatedCount(), run.getDeletedCount(), run.getUnchangedCount(), run.getLinkCandidateCount(),
                run.getLinkCreatedCount(), run.getLinkDeletedCount(), run.getLinkPendingCount(),
                run.getPublishedOffset(),
                run.getErrorCode(), run.getErrorSummary(),
                run.getCreatedBy(), run.getCreatedAt(), run.getStartedAt(), run.getFinishedAt()
        );
    }
}
