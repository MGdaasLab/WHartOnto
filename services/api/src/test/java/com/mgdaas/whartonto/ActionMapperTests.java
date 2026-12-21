package com.mgdaas.whartonto;

import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionRun;
import com.mgdaas.whartonto.action.model.ActionRunObjectResult;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.action.model.ObjectPropertyEdit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ActionMapperTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private ActionMapper actionMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID objectTypeId;
    private UUID objectId;

    @BeforeEach
    void cleanTables() {
        ActionTestFixture.clean(jdbcTemplate, PROJECT_ID.toString());
        objectTypeId = ActionTestFixture.insertObjectType(
                jdbcTemplate, PROJECT_ID.toString(), ADMIN_USER_ID.toString(),
                "mapper_ot_" + UUID.randomUUID().toString().substring(0, 8));
        objectId = ActionTestFixture.insertObject(
                jdbcTemplate, PROJECT_ID.toString(), ADMIN_USER_ID.toString(),
                objectTypeId, "OBJ-" + UUID.randomUUID().toString().substring(0, 8), "{}");
    }

    private UUID insertObject(String primaryKey) {
        return ActionTestFixture.insertObject(
                jdbcTemplate, PROJECT_ID.toString(), ADMIN_USER_ID.toString(),
                objectTypeId, primaryKey, "{}");
    }

    private ActionType insertType(String code) {
        ActionType type = new ActionType();
        type.setId(UUID.randomUUID());
        type.setProjectId(PROJECT_ID);
        type.setCode(code);
        type.setName("动作 " + code);
        type.setTargetObjectTypeId(objectTypeId);
        type.setStatus("ENABLED");
        type.setParametersSchemaJson("[]");
        type.setPropertyRulesJson("[]");
        type.setPreconditionsJson("[]");
        type.setSideEffectsJson("[]");
        type.setVersion(1);
        type.setCreatedBy(ADMIN_USER_ID);
        type.setUpdatedBy(ADMIN_USER_ID);
        type.setCreatedAt(LocalDateTime.now());
        type.setUpdatedAt(LocalDateTime.now());
        actionMapper.insertActionType(type);
        return type;
    }

    private ActionRun insertRun(ActionType type, String requestId) {
        ActionRun run = new ActionRun();
        run.setId(UUID.randomUUID());
        run.setProjectId(PROJECT_ID);
        run.setActionTypeId(type.getId());
        run.setRequestId(requestId);
        run.setStatus("RUNNING");
        run.setRequestedBy(ADMIN_USER_ID);
        run.setStatsJson("{}");
        run.setStartedAt(LocalDateTime.now());
        run.setCreatedAt(LocalDateTime.now());
        actionMapper.insertActionRun(run);
        return run;
    }

    @Test
    void actionTypeCrudFollowsProjectScopeAndVersionOptimism() {
        ActionType type = insertType("crud_check");
        Optional<ActionType> loaded = actionMapper.findActionType(PROJECT_ID, type.getId());
        assertThat(loaded).isPresent();
        assertThat(loaded.get().getCode()).isEqualTo("crud_check");
        assertThat(loaded.get().getStatus()).isEqualTo("ENABLED");

        // project isolation
        assertThat(actionMapper.findActionType(UUID.randomUUID(), type.getId())).isEmpty();

        // optimistic update requires version match
        type.setName("动作 更新");
        type.setVersion(2);
        assertThat(actionMapper.updateActionType(type)).isEqualTo(1);
        assertThat(actionMapper.findActionType(PROJECT_ID, type.getId()).orElseThrow().getVersion()).isEqualTo(2);

        // stale version rejected
        type.setVersion(99);
        assertThat(actionMapper.updateActionType(type)).isEqualTo(0);

        // unique code per project
        assertThatThrownBy(() -> insertType("crud_check"))
                .isInstanceOf(DuplicateKeyException.class);

        // list ordered by updated_at desc
        ActionType second = insertType("crud_second");
        List<ActionType> all = actionMapper.findActionTypes(PROJECT_ID, null, null, false, 100, 0);
        assertThat(all).extracting(ActionType::getCode).contains("crud_check", "crud_second");
        assertThat(all.getFirst().getId()).isEqualTo(second.getId());
    }

    @Test
    void bumpActionTypeVersionGuardsExpectedVersion() {
        ActionType type = insertType("bump_check");
        assertThat(actionMapper.bumpActionTypeVersion(PROJECT_ID, type.getId(), 1, "DISABLED", ADMIN_USER_ID, LocalDateTime.now()))
                .isEqualTo(1);
        ActionType loaded = actionMapper.findActionType(PROJECT_ID, type.getId()).orElseThrow();
        assertThat(loaded.getStatus()).isEqualTo("DISABLED");
        assertThat(loaded.getVersion()).isEqualTo(2);

        // stale expected version rejected
        assertThat(actionMapper.bumpActionTypeVersion(PROJECT_ID, type.getId(), 1, "ENABLED", ADMIN_USER_ID, LocalDateTime.now()))
                .isEqualTo(0);
    }

    @Test
    void findActionTypesFiltersPaginatesAndCounts() {
        ActionType gold = insertType("filter_gold");
        insertType("filter_silver");
        insertType("other_gold");
        // mixed-case column data: exercises LOWER(code)/LOWER(name) on the DB side
        insertType("Page_Beta_Mixed");
        // disabled type should be excluded when enabledOnly
        ActionType disabled = insertType("filter_disabled");
        jdbcTemplate.update("UPDATE action_type SET status = 'DISABLED' WHERE id = ?", disabled.getId());
        // isolate description search
        jdbcTemplate.update("UPDATE action_type SET description = '客户等级调整' WHERE id = ?", gold.getId());

        // q matches name (case-insensitive): "动作 FILTER_GOLD" vs q "filter_gold"
        List<ActionType> byName = actionMapper.findActionTypes(
                PROJECT_ID, "filter_gold", null, false, 10, 0);
        assertThat(byName).extracting(ActionType::getCode).containsExactly("filter_gold");

        // q matches code partial
        List<ActionType> byCode = actionMapper.findActionTypes(
                PROJECT_ID, "silver", null, false, 10, 0);
        assertThat(byCode).extracting(ActionType::getCode).containsExactly("filter_silver");

        // lowercase q matches mixed-case column data via LOWER(col) — dies if LOWER() is dropped
        assertThat(actionMapper.findActionTypes(
                PROJECT_ID, "page_beta_mixed", null, false, 10, 0))
                .extracting(ActionType::getCode).containsExactly("Page_Beta_Mixed");

        // q matches description
        List<ActionType> byDescription = actionMapper.findActionTypes(
                PROJECT_ID, "等级调整", null, false, 10, 0);
        assertThat(byDescription).extracting(ActionType::getCode).contains("filter_gold");

        // q with wildcards is inert: the mapper escapes LIKE wildcards (ESCAPE '!'),
        // so filter%gold matches nothing — the service layer only trims + lowercases
        assertThat(actionMapper.findActionTypes(
                PROJECT_ID, "filter%gold", null, false, 10, 0)).isEmpty();

        // targetObjectTypeId filter + enabledOnly combo
        List<ActionType> filtered = actionMapper.findActionTypes(
                PROJECT_ID, null, objectTypeId, true, 10, 0);
        assertThat(filtered).extracting(ActionType::getCode)
                .contains("filter_gold", "filter_silver", "other_gold", "Page_Beta_Mixed")
                .doesNotContain("filter_disabled");

        // pagination window
        List<ActionType> page2 = actionMapper.findActionTypes(
                PROJECT_ID, null, null, false, 2, 2);
        assertThat(page2).hasSize(2);

        // count agrees with unbounded list size
        long total = actionMapper.countActionTypes(PROJECT_ID, null, null, false);
        assertThat(total).isEqualTo(actionMapper.findActionTypes(PROJECT_ID, null, null, false, 100, 0).size());
        assertThat(actionMapper.countActionTypes(PROJECT_ID, "filter", null, false)).isEqualTo(3);
        assertThat(actionMapper.countActionTypes(PROJECT_ID, null, objectTypeId, true)).isEqualTo(4);
    }

    @Test
    void existsByCodeIsProjectScoped() {
        insertType("exists_check");
        assertThat(actionMapper.existsByCode(PROJECT_ID, "exists_check")).isTrue();
        assertThat(actionMapper.existsByCode(PROJECT_ID, "missing_code")).isFalse();
        assertThat(actionMapper.existsByCode(UUID.randomUUID(), "exists_check")).isFalse();
    }

    @Test
    void findActionRunsSearchesAcrossTypeJoinAndRequester() {
        ActionType type = insertType("runs_search");
        ActionRun run = insertRun(type, "req-search-1");
        insertRun(type, "req-other");

        // q matches joined action type name "动作 runs_search"
        assertThat(actionMapper.findActionRuns(PROJECT_ID, "runs_search", 10, 0))
                .extracting(ActionRun::getId).contains(run.getId());

        // q matches request_id
        assertThat(actionMapper.findActionRuns(PROJECT_ID, "req-search", 10, 0))
                .extracting(ActionRun::getId).contains(run.getId());

        // q matches requested_by uuid string prefix
        String requester = ADMIN_USER_ID.toString().substring(0, 8);
        assertThat(actionMapper.findActionRuns(PROJECT_ID, requester, 10, 0))
                .extracting(ActionRun::getId).contains(run.getId());

        // no match
        assertThat(actionMapper.findActionRuns(PROJECT_ID, "no-such-keyword", 10, 0)).isEmpty();

        // pagination + count
        insertRun(type, "req-search-2");
        assertThat(actionMapper.findActionRuns(PROJECT_ID, null, 2, 0)).hasSize(2);
        assertThat(actionMapper.findActionRuns(PROJECT_ID, null, 2, 2)).hasSize(1);
        assertThat(actionMapper.countActionRuns(PROJECT_ID, null)).isEqualTo(3);
        assertThat(actionMapper.countActionRuns(PROJECT_ID, "req-search")).isEqualTo(2);
    }

    @Test
    void actionRunRequestUniquenessAndLifecycle() {
        ActionType type = insertType("run_check");
        ActionRun run = insertRun(type, "req-unique-1");
        assertThat(actionMapper.findActionRunByRequest(PROJECT_ID, "req-unique-1"))
                .hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(run.getId()));

        assertThatThrownBy(() -> insertRun(type, "req-unique-1"))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(actionMapper.lockActionRun(PROJECT_ID, run.getId())).isEqualTo(run.getId());

        assertThat(actionMapper.finishActionRun(
                PROJECT_ID, run.getId(), "PARTIAL",
                "{\"succeeded\":2,\"failed\":1,\"total\":3}", null, null, LocalDateTime.now()))
                .isEqualTo(1);
        ActionRun finished = actionMapper.findActionRun(PROJECT_ID, run.getId()).orElseThrow();
        assertThat(finished.getStatus()).isEqualTo("PARTIAL");
        assertThat(finished.getStatsJson()).contains("\"failed\":1");
        assertThat(finished.getFinishedAt()).isNotNull();

        // cross-project isolation
        assertThat(actionMapper.findActionRun(UUID.randomUUID(), run.getId())).isEmpty();
    }

    @Test
    void objectResultRowsPersistPerObjectOutcomes() {
        ActionType type = insertType("result_check");
        ActionRun run = insertRun(type, "req-result-1");
        UUID other = insertObject("OBJ-other");

        ActionRunObjectResult ok = new ActionRunObjectResult();
        ok.setId(UUID.randomUUID());
        ok.setProjectId(PROJECT_ID);
        ok.setActionRunId(run.getId());
        ok.setObjectId(objectId);
        ok.setStatus("SUCCEEDED");
        ok.setAppliedEditCount(2);
        // 显式错开时间戳:同毫秒插入时排序回退到随机 UUID,顺序不确定(存量 ORDER BY created_at, id)
        ok.setCreatedAt(LocalDateTime.now().withNano(0));
        actionMapper.insertActionRunObjectResult(ok);

        ActionRunObjectResult failed = new ActionRunObjectResult();
        failed.setId(UUID.randomUUID());
        failed.setProjectId(PROJECT_ID);
        failed.setActionRunId(run.getId());
        failed.setObjectId(other);
        failed.setStatus("FAILED");
        failed.setErrorCode("ACTION_PRECONDITION_FAILED");
        failed.setErrorMessage("precondition not met");
        failed.setAppliedEditCount(0);
        failed.setCreatedAt(LocalDateTime.now().withNano(0).plusSeconds(1));
        actionMapper.insertActionRunObjectResult(failed);

        List<ActionRunObjectResult> results = actionMapper.findActionRunObjectResults(PROJECT_ID, run.getId());
        assertThat(results).hasSize(2);
        assertThat(results).extracting(ActionRunObjectResult::getStatus)
                .containsExactly("SUCCEEDED", "FAILED");
        assertThat(results.get(1).getErrorCode()).isEqualTo("ACTION_PRECONDITION_FAILED");
    }

    @Test
    void objectPropertyEditsTrackActiveAndRevertedStates() {
        ActionType type = insertType("edit_check");
        ActionRun run = insertRun(type, "req-edit-1");

        ObjectPropertyEdit edit = new ObjectPropertyEdit();
        edit.setId(UUID.randomUUID());
        edit.setProjectId(PROJECT_ID);
        edit.setObjectId(objectId);
        edit.setPropertyCode("customer_level");
        edit.setActionRunId(run.getId());
        edit.setValueJson("\"DIAMOND\"");
        edit.setStatus("ACTIVE");
        edit.setAppliedObjectVersion(1);
        edit.setCreatedAt(LocalDateTime.now());
        actionMapper.insertObjectPropertyEdit(edit);

        assertThat(actionMapper.findActiveObjectPropertyEdits(PROJECT_ID, objectId)).hasSize(1);
        assertThat(actionMapper.findObjectIdsByRunEdits(PROJECT_ID, run.getId()))
                .containsExactly(objectId);

        assertThat(actionMapper.markObjectPropertyEditsReverted(PROJECT_ID, run.getId(), LocalDateTime.now()))
                .isEqualTo(1);
        assertThat(actionMapper.findActiveObjectPropertyEdits(PROJECT_ID, objectId)).isEmpty();
        // history retained
        assertThat(actionMapper.findObjectPropertyEditsByRun(PROJECT_ID, run.getId())).hasSize(1);
        assertThat(actionMapper.findObjectPropertyEditsByRun(PROJECT_ID, run.getId()).getFirst().getStatus())
                .isEqualTo("REVERTED");
        // idempotent revert
        assertThat(actionMapper.markObjectPropertyEditsReverted(PROJECT_ID, run.getId(), LocalDateTime.now()))
                .isZero();
    }

    @Test
    void sideEffectClaimLifecycleCoversDueSelectionAndTerminalStates() {
        ActionType type = insertType("side_effect_check");
        ActionRun run = insertRun(type, "req-se-1");

        ActionSideEffect effect = new ActionSideEffect();
        effect.setId(UUID.randomUUID());
        effect.setProjectId(PROJECT_ID);
        effect.setActionRunId(run.getId());
        effect.setDeliveryType("WEBHOOK");
        effect.setPayloadJson("{}");
        effect.setStatus("PENDING");
        effect.setAttempts(0);
        effect.setMaxAttempts(8);
        effect.setNextAttemptAt(LocalDateTime.now().minusMinutes(1));
        effect.setCreatedAt(LocalDateTime.now());
        actionMapper.insertActionSideEffect(effect);

        // due selection picks it up, claim sets lease
        List<ActionSideEffect> due = actionMapper.findDueActionSideEffects(LocalDateTime.now(), 10);
        assertThat(due).extracting(ActionSideEffect::getId).contains(effect.getId());
        assertThat(actionMapper.claimActionSideEffects(
                List.of(effect.getId()), "worker-1", LocalDateTime.now().plusSeconds(30)))
                .isEqualTo(1);

        // success path
        assertThat(actionMapper.completeActionSideEffect(
                PROJECT_ID, effect.getId(), "DISPATCHED", LocalDateTime.now(), null))
                .isEqualTo(1);
        ActionSideEffect done = actionMapper.findActionSideEffect(PROJECT_ID, effect.getId()).orElseThrow();
        assertThat(done.getStatus()).isEqualTo("DISPATCHED");
        assertThat(done.getDispatchedAt()).isNotNull();
        assertThat(done.getLeaseOwner()).isNull();

        // failure path with retry, then dead
        ActionSideEffect retry = new ActionSideEffect();
        retry.setId(UUID.randomUUID());
        retry.setProjectId(PROJECT_ID);
        retry.setActionRunId(run.getId());
        retry.setDeliveryType("WEBHOOK");
        retry.setPayloadJson("{}");
        retry.setStatus("FAILED");
        retry.setAttempts(7);
        retry.setMaxAttempts(8);
        retry.setNextAttemptAt(LocalDateTime.now().minusMinutes(1));
        retry.setLastError("HTTP 503");
        retry.setCreatedAt(LocalDateTime.now());
        actionMapper.insertActionSideEffect(retry);

        assertThat(actionMapper.findDueActionSideEffects(LocalDateTime.now(), 10))
                .extracting(ActionSideEffect::getId).contains(retry.getId());
        assertThat(actionMapper.failActionSideEffect(
                PROJECT_ID, retry.getId(), 8, "DEAD", LocalDateTime.now().plusMinutes(5), "HTTP 503"))
                .isEqualTo(1);
        assertThat(actionMapper.findDueActionSideEffects(LocalDateTime.now().plusMinutes(10), 10))
                .extracting(ActionSideEffect::getId).doesNotContain(retry.getId());

        // manual retry resets DEAD only
        assertThat(actionMapper.resetActionSideEffect(PROJECT_ID, retry.getId())).isEqualTo(1);
        assertThat(actionMapper.findActionSideEffect(PROJECT_ID, retry.getId()).orElseThrow().getStatus())
                .isEqualTo("PENDING");
        assertThat(actionMapper.resetActionSideEffect(PROJECT_ID, retry.getId())).isZero();
    }
}
