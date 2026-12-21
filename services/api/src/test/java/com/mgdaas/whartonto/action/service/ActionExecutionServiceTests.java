package com.mgdaas.whartonto.action.service;

import com.mgdaas.whartonto.action.api.ActionDtos.ActionRunSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ExecuteActionRequest;
import com.mgdaas.whartonto.action.api.ActionDtos.ObjectResultSummary;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * WHONTO-38 Task 7: 动作执行数据级授权（服务层 H2 集成测试）。
 * 覆盖 spec §4.2 写路径：Apply-DENY 403、行不可见 SKIPPED、属性 Edit-DENY 整单拒绝、
 * 成功后规则重打标（source=RULE UPSERT、不覆盖 MANUAL）、revert 同校验、admin 豁免、
 * 幂等重放不做二次校验。
 */
@SpringBootTest
@ActiveProfiles("test")
class ActionExecutionServiceTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(ADMIN_USER_ID, "admin", "Admin", "a@t.cn", 0);
    private static final CurrentUser ANALYST = new CurrentUser(ANALYST_USER_ID, "analyst", "Analyst", "a@t.cn", 0);

    @Autowired
    private ActionExecutionService service;
    @Autowired
    private ActionMapper actionMapper;
    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID projectId;
    private UUID objectTypeId;
    private UUID levelPropertyId;
    private UUID bankAccountPropertyId;

    @BeforeEach
    void seedIsolatedProject() {
        projectId = UUID.randomUUID();
        objectTypeId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '动作授权测试项目', 'action authz 隔离项目', 'ACTIVE', ?)
                """, projectId, "actz-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
        jdbc.update("INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'PROJECT_ADMIN')",
                UUID.randomUUID(), projectId, ADMIN_USER_ID);
        jdbc.update("INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'ANALYST')",
                UUID.randomUUID(), projectId, ANALYST_USER_ID);
        jdbc.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, 'orders', 'Orders', 'ACTIVE', ?)
                """, objectTypeId, projectId, ADMIN_USER_ID);
        levelPropertyId = insertProperty("level");
        insertProperty("status");
        bankAccountPropertyId = insertProperty("bank_account");
    }

    @AfterEach
    void dropIsolatedProject() {
        CurrentUserContext.clear();
        evaluator.evictProject(projectId);
        jdbc.update("DELETE FROM object_search_outbox WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_change_log WHERE object_record_id IN (SELECT id FROM object_record WHERE project_id = ?)", projectId);
        jdbc.update("DELETE FROM audit_event WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_side_effect WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_run_object_result WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_property_edit WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_run WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM marking_rule WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_type WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM project WHERE id = ?", projectId);
    }

    /* ===== 1. Apply-DENY → 403 ACTION_APPLY_FORBIDDEN ===== */

    @Test
    void applyDeniedUserCannotExecuteActionType() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_apply_deny");
        UUID objectId = insertObject("CUST-1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        insertGrant(ANALYST_USER_ID, "ACTION_APPLY_DENY", null, null, typeId);

        CurrentUserContext.set(ANALYST);
        AppException exception = assertThrows(AppException.class,
                () -> execute(typeId, "req-apply-deny", "DIAMOND", List.of(objectId)));

        assertThat(exception.getErrorCode()).isEqualTo("ACTION_APPLY_FORBIDDEN");
        // deny fires before any new work: no run row, no edit row
        Integer runs = jdbc.queryForObject("SELECT COUNT(*) FROM action_run WHERE project_id = ?", Integer.class, projectId);
        assertThat(runs).isZero();
    }

    /* ===== 幂等重放不做二次校验（replay 先于 deny 判定） ===== */

    @Test
    void idempotentReplaySkipsDenyRevalidation() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_replay");
        UUID objectId = insertObject("CUST-R1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");

        CurrentUserContext.set(ANALYST);
        ActionRunSummary first = execute(typeId, "req-replay", "DIAMOND", List.of(objectId));
        assertThat(first.status()).isEqualTo("SUCCEEDED");

        // after the fact the analyst gets denied — replay of the same requestId must still return the run
        insertGrant(ANALYST_USER_ID, "ACTION_APPLY_DENY", null, null, typeId);
        evaluator.evictProject(projectId);
        ActionRunSummary replay = execute(typeId, "req-replay", "GOLD", List.of(objectId));

        assertThat(replay.id()).isEqualTo(first.id());
        assertThat(replay.status()).isEqualTo("SUCCEEDED");
    }

    /* ===== 显式 objectIds 不存在 → 业务错误码 ACTION_OBJECT_NOT_FOUND（不触发 FK 违例 500） ===== */

    @Test
    void missingTargetObjectIdYieldsBusinessErrorNotSqlLeak() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_missing_target");
        UUID existing = insertObject("CUST-OK", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID missing = UUID.randomUUID(); // 合法 UUID 但实例表中不存在

        CurrentUserContext.set(ADMIN);
        AppException exception = assertThrows(AppException.class,
                () -> execute(typeId, "req-missing-target", "DIAMOND", List.of(existing, missing)));

        // 业务错误码可自纠错，错误消息只含缺失的 id，不含 SQL/表名/约束名
        assertThat(exception.getErrorCode()).isEqualTo("ACTION_OBJECT_NOT_FOUND");
        assertThat(exception.getMessage()).contains(missing.toString());
        assertThat(exception.getMessage()).doesNotContain("action_run_object_result", "foreign key", "constraint");

        // 整单拒绝：不留 run 行、不留逐对象结果行，存在的对象也不被改动
        Integer runs = jdbc.queryForObject("SELECT COUNT(*) FROM action_run WHERE project_id = ?", Integer.class, projectId);
        assertThat(runs).isZero();
        Integer results = jdbc.queryForObject(
                "SELECT COUNT(*) FROM action_run_object_result WHERE project_id = ?", Integer.class, projectId);
        assertThat(results).isZero();
        assertThat(effectiveOf(existing)).contains("GOLD");
    }

    /* ===== 2. 行不可见 → SKIPPED / OBJECT_NOT_VISIBLE（不回显身份） ===== */

    @Test
    void invisibleRowIsSkippedWithoutIdentityLeak() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_row_skip");
        UUID markingId = insertMarking("CONFIDENTIAL");
        UUID visibleA = insertObject("CUST-A", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID visibleB = insertObject("CUST-B", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID invisible = insertObject("CUST-SECRET", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        markObject(invisible, markingId); // analyst has no clearance → row invisible

        CurrentUserContext.set(ANALYST);
        ActionRunSummary summary = execute(typeId, "req-row-skip", "DIAMOND",
                List.of(visibleA, visibleB, invisible));

        assertThat(summary.status()).isEqualTo("PARTIAL");
        assertThat(summary.succeeded()).isEqualTo(2);
        assertThat(summary.failed()).isZero();

        ObjectResultSummary skipped = resultOf(summary, invisible);
        assertThat(skipped.status()).isEqualTo("SKIPPED");
        assertThat(skipped.errorCode()).isEqualTo("OBJECT_NOT_VISIBLE");
        assertThat(skipped.errorMessage()).isEqualTo("object not visible to current user");
        // 错误信息不回显对象身份：无 uuid、无主键
        assertThat(skipped.errorMessage()).doesNotContain(invisible.toString()).doesNotContain("CUST-SECRET");
        assertThat(resultOf(summary, visibleA).status()).isEqualTo("SUCCEEDED");
        assertThat(resultOf(summary, visibleB).status()).isEqualTo("SUCCEEDED");

        // 主键也不回显：SKIPPED 行 primaryKey 为空（行不可见时不泄露业务主键），SUCCEEDED 行保留
        assertThat(skipped.primaryKey()).isNullOrEmpty();
        assertThat(resultOf(summary, visibleA).primaryKey()).isEqualTo("CUST-A");
        assertThat(resultOf(summary, visibleB).primaryKey()).isEqualTo("CUST-B");

        // 审计负载包含 skipped 计数（与 stats 节点一致）；H2 JSON 列 CAST 会带转义，先去反斜杠
        String auditPayload = jdbc.queryForObject("""
                SELECT CAST(payload_json AS VARCHAR) FROM audit_event
                WHERE project_id = ? AND event_type = 'ACTION_EXECUTED' AND resource_id = ?
                """, String.class, projectId, summary.id().toString());
        assertThat(auditPayload.replace("\\", "")).contains("\"skipped\":1");

        // invisible object untouched
        String effective = effectiveOf(invisible);
        assertThat(effective).contains("GOLD").doesNotContain("DIAMOND");
    }

    /* ===== 3. propertyRules 写 Edit-DENY 属性 → 整单拒绝 ===== */

    @Test
    void propertyEditDeniedPropertyFailsWholeObjectWithoutPartialEdits() {
        // rules write both level (allowed) and bank_account (Edit-DENY) — whole object must be rejected
        UUID typeId = insertActionType(List.of(levelRule(), bankAccountRule()), "act_edit_deny");
        UUID objectId = insertObject("CUST-E1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        insertGrant(ANALYST_USER_ID, "PROPERTY_EDIT_DENY", null, bankAccountPropertyId, null);

        CurrentUserContext.set(ANALYST);
        ActionRunSummary summary = execute(typeId, "req-edit-deny", "DIAMOND", List.of(objectId));

        assertThat(summary.status()).isEqualTo("FAILED");
        ObjectResultSummary result = resultOf(summary, objectId);
        assertThat(result.status()).isEqualTo("FAILED");
        assertThat(result.errorCode()).isEqualTo("PROPERTY_EDIT_FORBIDDEN");

        // 整单拒绝：连允许的 level 属性也没有写任何 edit 行
        Integer edits = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_property_edit WHERE object_id = ?", Integer.class, objectId);
        assertThat(edits).isZero();
        assertThat(effectiveOf(objectId)).contains("GOLD").doesNotContain("DIAMOND");
    }

    /* ===== 4. 成功执行 + 规则命中 → object_marking UPSERT(source=RULE) ===== */

    @Test
    void successfulRunTriggersRuleMarkingUpsert() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_rule_hit");
        UUID markingId = insertMarking("HIGH_VALUE");
        UUID ruleId = insertMarkingRule("gold_to_confidential", markingId,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"DIAMOND\"}");
        UUID objectId = insertObject("CUST-M1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");

        CurrentUserContext.set(ADMIN);
        ActionRunSummary summary = execute(typeId, "req-rule-hit", "DIAMOND", List.of(objectId));
        assertThat(summary.status()).isEqualTo("SUCCEEDED");

        Map<String, Object> marking = jdbc.queryForMap(
                "SELECT source, marking_rule_id FROM object_marking WHERE object_record_id = ?", objectId);
        assertThat(marking.get("source")).isEqualTo("RULE");
        assertThat(marking.get("marking_rule_id")).isEqualTo(ruleId);
    }

    /* ===== 5. revert：行不可见 → SKIPPED（编辑保持 ACTIVE，对象不动） ===== */

    @Test
    void revertSkipsInvisibleRowsForRestrictedUser() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_revert_skip");
        UUID markingId = insertMarking("CONFIDENTIAL");
        UUID visibleA = insertObject("CUST-RA", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID invisible = insertObject("CUST-RSECRET", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        markObject(invisible, markingId);

        CurrentUserContext.set(ADMIN);
        ActionRunSummary run = execute(typeId, "req-revert-skip", "DIAMOND", List.of(visibleA, invisible));
        assertThat(run.status()).isEqualTo("SUCCEEDED");

        CurrentUserContext.set(ANALYST); // no clearance → invisible row not revertible
        var revert = service.revert(projectId, run.id());

        assertThat(revert.revertedEditCount()).isEqualTo(1);
        assertThat(revert.affectedObjectIds()).containsExactly(visibleA);

        // skipped object: edit still ACTIVE, effective still carries the admin run's edit
        String invisibleStatus = jdbc.queryForObject(
                "SELECT status FROM object_property_edit WHERE object_id = ?", String.class, invisible);
        assertThat(invisibleStatus).isEqualTo("ACTIVE");
        assertThat(effectiveOf(visibleA)).contains("GOLD").doesNotContain("DIAMOND");
        assertThat(effectiveOf(invisible)).contains("DIAMOND");
    }

    /* ===== 5b. revert：被拒属性编辑过的对象 → 拒绝恢复 ===== */

    @Test
    void revertRejectsObjectsTouchingEditDeniedProperties() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_revert_edit_deny");
        UUID objectId = insertObject("CUST-RB", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");

        CurrentUserContext.set(ADMIN);
        ActionRunSummary run = execute(typeId, "req-revert-edit-deny", "DIAMOND", List.of(objectId));

        insertGrant(ANALYST_USER_ID, "PROPERTY_EDIT_DENY", null, levelPropertyId, null);
        evaluator.evictProject(projectId);
        CurrentUserContext.set(ANALYST);
        var revert = service.revert(projectId, run.id());

        assertThat(revert.revertedEditCount()).isZero();
        assertThat(revert.affectedObjectIds()).isEmpty();
        String editStatus = jdbc.queryForObject(
                "SELECT status FROM object_property_edit WHERE object_id = ?", String.class, objectId);
        assertThat(editStatus).isEqualTo("ACTIVE");
        assertThat(effectiveOf(objectId)).contains("DIAMOND");
    }

    /* ===== 5c. revert：动作类型 Apply-DENY → 403 ===== */

    @Test
    void revertHonorsApplyDenyOnActionType() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_revert_apply_deny");
        UUID objectId = insertObject("CUST-RC", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");

        CurrentUserContext.set(ADMIN);
        ActionRunSummary run = execute(typeId, "req-revert-apply-deny", "DIAMOND", List.of(objectId));

        insertGrant(ANALYST_USER_ID, "ACTION_APPLY_DENY", null, null, typeId);
        evaluator.evictProject(projectId);
        CurrentUserContext.set(ANALYST);
        AppException exception = assertThrows(AppException.class, () -> service.revert(projectId, run.id()));

        assertThat(exception.getErrorCode()).isEqualTo("ACTION_APPLY_FORBIDDEN");
    }

    /* ===== 6. admin 豁免：deny 配置存在仍可执行 ===== */

    @Test
    void adminExecutesDespiteDenyGrants() {
        UUID typeId = insertActionType(List.of(levelRule(), bankAccountRule()), "act_admin_exempt");
        UUID markingId = insertMarking("CONFIDENTIAL");
        UUID objectId = insertObject("CUST-ADM", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        markObject(objectId, markingId);
        // deny everything relevant for the admin — PROJECT_ADMIN stays unrestricted
        insertGrant(ADMIN_USER_ID, "ACTION_APPLY_DENY", null, null, typeId);
        insertGrant(ADMIN_USER_ID, "PROPERTY_EDIT_DENY", null, bankAccountPropertyId, null);
        evaluator.evictProject(projectId);

        CurrentUserContext.set(ADMIN);
        ActionRunSummary summary = execute(typeId, "req-admin-exempt", "DIAMOND", List.of(objectId));

        assertThat(summary.status()).isEqualTo("SUCCEEDED");
        assertThat(effectiveOf(objectId)).contains("DIAMOND").contains("MASKED");
    }

    /* ===== 7. UPSERT 不覆盖既有 MANUAL 标记 ===== */

    @Test
    void ruleUpsertDoesNotOverwriteManualMarking() {
        UUID typeId = insertActionType(List.of(levelRule()), "act_manual_keep");
        UUID markingId = insertMarking("HIGH_VALUE");
        UUID ruleId = insertMarkingRule("gold_to_confidential", markingId,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"DIAMOND\"}");
        UUID withObject = insertObject("CUST-M2", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID manualObject = insertObject("CUST-M3", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID manualMarkingRowId = markObject(manualObject, markingId); // MANUAL row already present

        CurrentUserContext.set(ADMIN);
        ActionRunSummary summary = execute(typeId, "req-manual-keep", "DIAMOND",
                List.of(withObject, manualObject));
        assertThat(summary.status()).isEqualTo("SUCCEEDED");

        // rule-created row for the first object
        Map<String, Object> created = jdbc.queryForMap(
                "SELECT source, marking_rule_id FROM object_marking WHERE object_record_id = ?", withObject);
        assertThat(created.get("source")).isEqualTo("RULE");
        assertThat(created.get("marking_rule_id")).isEqualTo(ruleId);

        // MANUAL row survives untouched (same row id, no rule attribution)
        Map<String, Object> manual = jdbc.queryForMap(
                "SELECT id, source, marking_rule_id FROM object_marking WHERE object_record_id = ?", manualObject);
        assertThat(manual.get("id")).isEqualTo(manualMarkingRowId);
        assertThat(manual.get("source")).isEqualTo("MANUAL");
        assertThat(manual.get("marking_rule_id")).isNull();
    }

    /* ===== helpers ===== */

    private ActionRunSummary execute(UUID typeId, String requestId, String newLevel, List<UUID> objectIds) {
        return service.execute(projectId, typeId,
                new ExecuteActionRequest(requestId, Map.of("newLevel", newLevel), objectIds, null));
    }

    private ObjectResultSummary resultOf(ActionRunSummary summary, UUID objectId) {
        return summary.objectResults().stream()
                .filter(result -> objectId.equals(result.objectId()))
                .findFirst().orElseThrow();
    }

    private String effectiveOf(UUID objectId) {
        Object value = jdbc.queryForObject(
                "SELECT effective_properties FROM object_record WHERE id = ?", Object.class, objectId);
        if (value instanceof byte[] bytes) {
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }

    private UUID insertProperty(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, 'STRING')
                """, id, projectId, objectTypeId, code, code);
        return id;
    }

    private String levelRule() {
        return """
                {"propertyId": "%s", "propertyCode": "level", "valueSource": "PARAM", "paramName": "newLevel", "staticValue": ""}
                """.formatted(levelPropertyId).trim();
    }

    private String bankAccountRule() {
        return """
                {"propertyId": "%s", "propertyCode": "bank_account", "valueSource": "STATIC", "paramName": "", "staticValue": "MASKED"}
                """.formatted(bankAccountPropertyId).trim();
    }

    /** Inserts an ENABLED action type writing the given property rules (direct mapper, no service validation). */
    private UUID insertActionType(List<String> propertyRules, String code) {
        ActionType type = new ActionType();
        type.setId(UUID.randomUUID());
        type.setProjectId(projectId);
        type.setCode(code);
        type.setName("动作 " + code);
        type.setTargetObjectTypeId(objectTypeId);
        type.setStatus("ENABLED");
        type.setParametersSchemaJson(
                "[{\"name\":\"newLevel\",\"label\":\"新等级\",\"type\":\"string\",\"required\":true,\"enumValues\":[]}]");
        type.setPropertyRulesJson("[" + String.join(",", propertyRules) + "]");
        type.setPreconditionsJson("[]");
        type.setSideEffectsJson("[]");
        type.setVersion(1);
        type.setCreatedBy(ADMIN_USER_ID);
        type.setUpdatedBy(ADMIN_USER_ID);
        type.setCreatedAt(LocalDateTime.now());
        type.setUpdatedAt(LocalDateTime.now());
        actionMapper.insertActionType(type);
        return type.getId();
    }

    private UUID insertObject(String primaryKey, String propertiesJson) {
        UUID objectId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, ?)
                """, objectId, projectId, objectTypeId, UUID.randomUUID(), primaryKey,
                propertiesJson, propertiesJson, "a".repeat(64), UUID.randomUUID());
        return objectId;
    }

    private UUID insertMarking(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO security_marking (id, project_id, code, name, created_by)
                VALUES (?, ?, ?, ?, ?)
                """, id, projectId, code, code, ADMIN_USER_ID);
        return id;
    }

    private UUID insertMarkingRule(String name, UUID markingId, String conditionJson) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO marking_rule (id, project_id, name, object_type_id, marking_id, condition_json, enabled, created_by)
                VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, TRUE, ?)
                """, id, projectId, name, objectTypeId, markingId, conditionJson, ADMIN_USER_ID);
        return id;
    }

    /** Manual marking row; returns its row id. */
    private UUID markObject(UUID objectId, UUID markingId) {
        UUID rowId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source, created_by)
                VALUES (?, ?, ?, ?, 'MANUAL', ?)
                """, rowId, projectId, objectId, markingId, ADMIN_USER_ID);
        return rowId;
    }

    private void insertGrant(UUID userId, String grantType, UUID objectTypeId, UUID propertyId, UUID actionTypeId) {
        jdbc.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, userId, objectTypeId, propertyId, actionTypeId, grantType,
                ADMIN_USER_ID);
    }
}
