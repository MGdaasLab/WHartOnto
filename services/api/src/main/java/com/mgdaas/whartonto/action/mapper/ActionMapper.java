package com.mgdaas.whartonto.action.mapper;

import com.mgdaas.whartonto.action.model.ActionRun;
import com.mgdaas.whartonto.action.model.ActionRunObjectResult;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.action.model.ObjectPropertyEdit;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface ActionMapper {

    /* ===== Action Type ===== */

    void insertActionType(ActionType type);

    int updateActionType(ActionType type);

    Optional<ActionType> findActionType(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<ActionType> findActionTypes(
            @Param("projectId") UUID projectId,
            @Param("q") String q,
            @Param("targetObjectTypeId") UUID targetObjectTypeId,
            @Param("enabledOnly") boolean enabledOnly,
            @Param("size") int size,
            @Param("offset") long offset
    );

    long countActionTypes(
            @Param("projectId") UUID projectId,
            @Param("q") String q,
            @Param("targetObjectTypeId") UUID targetObjectTypeId,
            @Param("enabledOnly") boolean enabledOnly
    );

    boolean existsByCode(@Param("projectId") UUID projectId, @Param("code") String code);

    int bumpActionTypeVersion(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("expectedVersion") long expectedVersion,
            @Param("status") String status,
            @Param("updatedBy") UUID updatedBy,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    /* ===== Action Run ===== */

    void insertActionRun(ActionRun run);

    Optional<ActionRun> findActionRun(@Param("projectId") UUID projectId, @Param("id") UUID id);

    Optional<ActionRun> findActionRunByRequest(@Param("projectId") UUID projectId, @Param("requestId") String requestId);

    UUID lockActionRun(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<ActionRun> findActionRuns(
            @Param("projectId") UUID projectId,
            @Param("q") String q,
            @Param("size") int size,
            @Param("offset") long offset
    );

    long countActionRuns(@Param("projectId") UUID projectId, @Param("q") String q);

    int finishActionRun(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("statsJson") String statsJson,
            @Param("errorCode") String errorCode,
            @Param("errorMessage") String errorMessage,
            @Param("finishedAt") LocalDateTime finishedAt
    );

    void insertActionRunObjectResult(ActionRunObjectResult result);

    List<ActionRunObjectResult> findActionRunObjectResults(@Param("projectId") UUID projectId, @Param("actionRunId") UUID actionRunId);

    /* ===== Object Property Edit ===== */

    void insertObjectPropertyEdit(ObjectPropertyEdit edit);

    List<ObjectPropertyEdit> findActiveObjectPropertyEdits(
            @Param("projectId") UUID projectId,
            @Param("objectId") UUID objectId
    );

    List<ObjectPropertyEdit> findObjectPropertyEditsByRun(
            @Param("projectId") UUID projectId,
            @Param("actionRunId") UUID actionRunId
    );

    List<UUID> findObjectIdsByRunEdits(
            @Param("projectId") UUID projectId,
            @Param("actionRunId") UUID actionRunId
    );

    int markObjectPropertyEditsReverted(
            @Param("projectId") UUID projectId,
            @Param("actionRunId") UUID actionRunId,
            @Param("revertedAt") LocalDateTime revertedAt
    );

    /** WHONTO-38 Task 7：按对象集合撤销（revert 授权过滤后只撤允许的对象）。 */
    int markObjectPropertyEditsRevertedForObjects(
            @Param("projectId") UUID projectId,
            @Param("actionRunId") UUID actionRunId,
            @Param("objectIds") List<UUID> objectIds,
            @Param("revertedAt") LocalDateTime revertedAt
    );

    /* ===== Action Side Effect ===== */

    void insertActionSideEffect(ActionSideEffect effect);

    List<ActionSideEffect> findActionSideEffectsByRun(
            @Param("projectId") UUID projectId,
            @Param("actionRunId") UUID actionRunId
    );

    Optional<ActionSideEffect> findActionSideEffect(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<ActionSideEffect> findDueActionSideEffects(
            @Param("now") LocalDateTime now,
            @Param("limit") int limit
    );

    int claimActionSideEffects(
            @Param("ids") List<UUID> ids,
            @Param("owner") String owner,
            @Param("leaseUntil") LocalDateTime leaseUntil
    );

    int completeActionSideEffect(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("dispatchedAt") LocalDateTime dispatchedAt,
            @Param("lastError") String lastError
    );

    int failActionSideEffect(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("attempts") int attempts,
            @Param("status") String status,
            @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
            @Param("lastError") String lastError
    );

    int resetActionSideEffect(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    /* ===== FK link resolution ("edit the foreign key" semantics) ===== */

    /**
     * Finds INCOMING (FK-style) link mappings where the edited object type holds
     * the foreign key: the link target type equals the edited object type and the
     * mapping source field code matches the edited property code.
     */
    List<OntologyLinkMapping> findIncomingLinkMappingsForProperty(
            @Param("projectId") UUID projectId,
            @Param("fkHolderObjectTypeId") UUID fkHolderObjectTypeId,
            @Param("fkPropertyCode") String fkPropertyCode
    );
}
