package com.mgdaas.whartonto.runtime.mapper;

import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersionStatus;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.FunnelCandidate;
import com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate;
import com.mgdaas.whartonto.runtime.model.ObjectChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectLink;
import com.mgdaas.whartonto.runtime.model.ObjectLinkChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectLinkGroupRow;
import com.mgdaas.whartonto.runtime.model.ObjectLinkRow;
import com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.ObjectSourceState;
import com.mgdaas.whartonto.runtime.model.ObjectSet;
import com.mgdaas.whartonto.runtime.model.ObjectPropertyContribution;
import com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink;
import com.mgdaas.whartonto.runtime.search.ObjectSearchOutboxEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface RuntimeMapper {
    UUID lockDataset(@Param("projectId") UUID projectId, @Param("datasetId") UUID datasetId);

    long nextDatasetVersionNo(@Param("datasetId") UUID datasetId);

    void insertDatasetVersion(DatasetVersion version);

    Optional<DatasetVersion> findDatasetVersion(@Param("projectId") UUID projectId, @Param("id") UUID id);

    UUID lockDatasetVersion(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<DatasetVersion> findDatasetVersions(@Param("projectId") UUID projectId, @Param("datasetId") UUID datasetId);

    Optional<DatasetVersion> findLatestConsumableDatasetVersion(
            @Param("projectId") UUID projectId,
            @Param("datasetId") UUID datasetId
    );

    List<DatasetVersion> findDirectHydrationVersions(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId,
            @Param("limit") int limit
    );

    int commitDatasetVersion(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("reportedRowCount") Long reportedRowCount,
            @Param("checksum") String checksum,
            @Param("watermarkJson") String watermarkJson,
            @Param("committedAt") LocalDateTime committedAt
    );

    int abortDatasetVersion(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int transitionDatasetVersion(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("expectedStatus") DatasetVersionStatus expectedStatus,
            @Param("status") DatasetVersionStatus status,
            @Param("activeSlot") Integer activeSlot,
            @Param("consumedAt") LocalDateTime consumedAt,
            @Param("errorSummary") String errorSummary,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    void insertFunnelRun(FunnelRun run);

    Optional<FunnelRun> findFunnelRun(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<FunnelRun> findFunnelRuns(
            @Param("projectId") UUID projectId,
            @Param("datasetVersionId") UUID datasetVersionId
    );

    List<FunnelRun> findLatestFunnelRunsByDatasetVersionIds(
            @Param("projectId") UUID projectId,
            @Param("datasetVersionIds") List<UUID> datasetVersionIds
    );

    List<FunnelRun> findLatestFunnelRunsByDatasetVersionIdsAndMappingId(
            @Param("projectId") UUID projectId,
            @Param("datasetVersionIds") List<UUID> datasetVersionIds,
            @Param("mappingId") UUID mappingId
    );

    Optional<FunnelRun> findActiveFunnelRun(
            @Param("projectId") UUID projectId,
            @Param("datasetVersionId") UUID datasetVersionId,
            @Param("mappingId") UUID mappingId
    );

    int nextFunnelAttemptNo(
            @Param("datasetVersionId") UUID datasetVersionId,
            @Param("mappingId") UUID mappingId
    );

    int deleteFunnelCandidates(@Param("funnelRunId") UUID funnelRunId);

    void insertFunnelCandidate(FunnelCandidate candidate);

    int deleteFunnelLinkCandidates(@Param("funnelRunId") UUID funnelRunId);

    int insertFunnelLinkCandidate(FunnelLinkCandidate candidate);

    Optional<FunnelRun> findFunnelRunForUpdate(@Param("id") UUID id);

    List<FunnelCandidate> findFunnelCandidates(@Param("funnelRunId") UUID funnelRunId);

    List<FunnelLinkCandidate> findFunnelLinkCandidates(@Param("funnelRunId") UUID funnelRunId);

    Optional<ObjectRecord> findObjectForUpdate(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("primaryKey") String primaryKey
    );

    Optional<ObjectRecord> findObjectForUpdateById(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    void insertObjectRecord(ObjectRecord record);

    int updateObjectRecord(ObjectRecord record);

    int refreshObjectObservation(ObjectRecord record);

    void insertObjectChangeLog(ObjectChangeLog changeLog);

    void upsertObjectSourceState(ObjectSourceState state);

    int deleteObjectSourceState(
            @Param("objectRecordId") UUID objectRecordId,
            @Param("mappingId") UUID mappingId
    );

    long countObjectSourceStates(@Param("objectRecordId") UUID objectRecordId);

    int deleteObjectPropertyContributions(
            @Param("objectRecordId") UUID objectRecordId,
            @Param("mappingId") UUID mappingId
    );

    void insertObjectPropertyContribution(ObjectPropertyContribution contribution);

    List<ObjectPropertyContribution> findObjectPropertyContributions(@Param("objectRecordId") UUID objectRecordId);

    int clearObjectPropertyWinners(@Param("objectRecordId") UUID objectRecordId);

    int markObjectPropertyWinner(@Param("id") UUID id);

    List<UUID> findMissingContributionObjectIds(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId,
            @Param("funnelRunId") UUID funnelRunId
    );

    int completeFunnelRun(
            @Param("id") UUID id,
            @Param("readCount") long readCount,
            @Param("createdCount") long createdCount,
            @Param("updatedCount") long updatedCount,
            @Param("deletedCount") long deletedCount,
            @Param("unchangedCount") long unchangedCount,
            @Param("linkCreatedCount") long linkCreatedCount,
            @Param("linkDeletedCount") long linkDeletedCount,
            @Param("linkPendingCount") long linkPendingCount,
            @Param("finishedAt") LocalDateTime finishedAt
    );

    int updateFunnelRunPublishedOffset(
            @Param("id") UUID id,
            @Param("publishedOffset") long publishedOffset,
            @Param("heartbeatAt") LocalDateTime heartbeatAt
    );

    int updateDatasetVersionPublishedOffset(
            @Param("id") UUID id,
            @Param("publishedOffset") long publishedOffset
    );

    long findDatasetVersionPublishedOffset(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<FunnelCandidate> findFunnelCandidatesAfter(
            @Param("funnelRunId") UUID funnelRunId,
            @Param("afterRowNumber") long afterRowNumber,
            @Param("limit") int limit
    );

    long countFunnelCandidates(@Param("funnelRunId") UUID funnelRunId);

    List<ObjectRecord> findObjectsByPrimaryKeys(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("primaryKeys") List<String> primaryKeys
    );

    List<UUID> findPendingFunnelRunIds(@Param("limit") int limit);

    int claimFunnelRun(@Param("id") UUID id, @Param("startedAt") LocalDateTime startedAt);

    int heartbeatFunnelRun(@Param("id") UUID id, @Param("heartbeatAt") LocalDateTime heartbeatAt);

    int failFunnelRun(
            @Param("id") UUID id,
            @Param("errorCode") String errorCode,
            @Param("errorSummary") String errorSummary,
            @Param("finishedAt") LocalDateTime finishedAt
    );

    int failStaleFunnelRun(
            @Param("id") UUID id,
            @Param("cutoff") LocalDateTime cutoff,
            @Param("errorCode") String errorCode,
            @Param("errorSummary") String errorSummary,
            @Param("finishedAt") LocalDateTime finishedAt
    );

    List<UUID> findStaleRunningRunIds(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);

    long countObjects(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default long countObjects(@Param("projectId") UUID projectId, @Param("objectTypeId") UUID objectTypeId) {
        return countObjects(projectId, objectTypeId, null);
    }

    List<ObjectRecord> findObjectPage(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("limit") int limit,
            @Param("offset") long offset,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default List<ObjectRecord> findObjectPage(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("limit") int limit,
            @Param("offset") long offset
    ) {
        return findObjectPage(projectId, objectTypeId, limit, offset, null);
    }

    List<ObjectRecord> findObjectCandidates(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("limit") int limit,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default List<ObjectRecord> findObjectCandidates(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("limit") int limit
    ) {
        return findObjectCandidates(projectId, objectTypeId, limit, null);
    }

    /**
     * WHONTO-38 Task 3：批量取对象标记（动作执行批量装载用）。
     * 调用方需保证 objectIds 非空（空列表无法拼出合法 IN 谓词）。
     */
    List<ObjectMarking> findObjectMarkings(
            @Param("projectId") UUID projectId,
            @Param("objectIds") List<UUID> objectIds
    );

    List<ObjectRecord> findObjectsByIds(
            @Param("projectId") UUID projectId,
            @Param("objectIds") List<UUID> objectIds
    );

    void insertObjectSearchOutbox(ObjectSearchOutboxEvent event);

    List<ObjectSearchOutboxEvent> findDueObjectSearchOutbox(
            @Param("now") LocalDateTime now,
            @Param("limit") int limit
    );

    int markObjectSearchOutboxProcessed(
            @Param("ids") List<UUID> ids,
            @Param("processedAt") LocalDateTime processedAt
    );

    int rescheduleObjectSearchOutbox(
            @Param("ids") List<UUID> ids,
            @Param("attemptCount") int attemptCount,
            @Param("nextRetryAt") LocalDateTime nextRetryAt,
            @Param("lastError") String lastError,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    void insertObjectSet(ObjectSet objectSet);

    void insertObjectSetMember(
            @Param("objectSetId") UUID objectSetId,
            @Param("objectRecordId") UUID objectRecordId,
            @Param("position") int position,
            @Param("createdAt") LocalDateTime createdAt
    );

    List<ObjectSet> findVisibleObjectSets(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    Optional<ObjectSet> findVisibleObjectSet(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("userId") UUID userId
    );

    Optional<ObjectSet> findObjectSet(@Param("projectId") UUID projectId, @Param("id") UUID id);

    long countActiveObjectSetMembers(@Param("projectId") UUID projectId, @Param("objectSetId") UUID objectSetId);

    List<ObjectRecord> findActiveObjectSetMembers(
            @Param("projectId") UUID projectId,
            @Param("objectSetId") UUID objectSetId,
            @Param("limit") int limit,
            @Param("offset") long offset
    );

    int deleteObjectSet(@Param("projectId") UUID projectId, @Param("id") UUID id);

    Optional<ObjectRecord> findObject(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("primaryKey") String primaryKey,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default Optional<ObjectRecord> findObject(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("primaryKey") String primaryKey
    ) {
        return findObject(projectId, objectTypeId, primaryKey, null);
    }

    UUID lockOntologyLinkMapping(
            @Param("projectId") UUID projectId,
            @Param("linkMappingId") UUID linkMappingId
    );

    int insertObjectLinkIfAbsent(ObjectLink link);

    int refreshObjectLinkObservation(ObjectLink link);

    Optional<ObjectLink> findObjectLink(
            @Param("projectId") UUID projectId,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("sourceObjectId") UUID sourceObjectId,
            @Param("targetObjectId") UUID targetObjectId
    );

    void upsertObjectLinkSourceState(ObjectLinkSourceState state);

    int deleteObjectLinkSourceState(
            @Param("objectLinkId") UUID objectLinkId,
            @Param("linkMappingId") UUID linkMappingId
    );

    long countObjectLinkSourceStates(@Param("objectLinkId") UUID objectLinkId);

    List<ObjectLink> findObjectLinksByMapping(
            @Param("projectId") UUID projectId,
            @Param("linkMappingId") UUID linkMappingId
    );

    List<ObjectLink> findObjectLinksForDeletedCandidates(
            @Param("projectId") UUID projectId,
            @Param("linkMappingId") UUID linkMappingId,
            @Param("funnelRunId") UUID funnelRunId,
            @Param("direction") String direction
    );

    int deleteObjectLink(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<ObjectLink> findObjectLinksByHolder(
            @Param("projectId") UUID projectId,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("objectId") UUID objectId,
            @Param("side") String side
    );

    void insertObjectLinkChangeLog(ObjectLinkChangeLog changeLog);

    int upsertUnresolvedObjectLink(UnresolvedObjectLink link);

    int deleteUnresolvedObjectLinksNotInRun(
            @Param("projectId") UUID projectId,
            @Param("linkMappingId") UUID linkMappingId,
            @Param("sourceRunId") UUID sourceRunId
    );

    List<UnresolvedObjectLink> findDueUnresolvedObjectLinks(
            @Param("now") LocalDateTime now,
            @Param("limit") int limit
    );

    int claimUnresolvedObjectLink(
            @Param("id") UUID id,
            @Param("expectedUpdatedAt") LocalDateTime expectedUpdatedAt,
            @Param("claimedAt") LocalDateTime claimedAt
    );

    int resolveUnresolvedObjectLink(@Param("id") UUID id, @Param("resolvedAt") LocalDateTime resolvedAt);

    int rescheduleUnresolvedObjectLink(
            @Param("id") UUID id,
            @Param("attemptCount") int attemptCount,
            @Param("lastError") String lastError,
            @Param("nextRetryAt") LocalDateTime nextRetryAt,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    long countObjectLinks(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId,
            @Param("direction") String direction,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default long countObjectLinks(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId,
            @Param("direction") String direction,
            @Param("linkTypeId") UUID linkTypeId
    ) {
        return countObjectLinks(projectId, objectId, direction, linkTypeId, null);
    }

    List<ObjectLinkRow> findObjectLinkPage(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId,
            @Param("direction") String direction,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("limit") int limit,
            @Param("offset") long offset,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

    default List<ObjectLinkRow> findObjectLinkPage(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId,
            @Param("direction") String direction,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("limit") int limit,
            @Param("offset") long offset
    ) {
        return findObjectLinkPage(projectId, objectId, direction, linkTypeId, limit, offset, null);
    }

    /** 起点对象的邻居按（link_type_id × neighbor_object_type_id × direction）分组计数，排除起点自身。 */
    List<ObjectLinkGroupRow> countObjectLinkGroups(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId,
            @Param("direction") String direction,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("filter") RowVisibilityFilter.Fragment filter
    );

}
