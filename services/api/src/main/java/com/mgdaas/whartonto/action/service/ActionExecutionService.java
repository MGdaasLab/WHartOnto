package com.mgdaas.whartonto.action.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionRunPage;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionRunSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ExecuteActionRequest;
import com.mgdaas.whartonto.action.api.ActionDtos.ObjectResultSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ParameterDefinition;
import com.mgdaas.whartonto.action.api.ActionDtos.Precondition;
import com.mgdaas.whartonto.action.api.ActionDtos.PropertyRule;
import com.mgdaas.whartonto.action.api.ActionDtos.RevertSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.SideEffectSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.WebhookSideEffect;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionRun;
import com.mgdaas.whartonto.action.model.ActionRunObjectResult;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.action.model.ObjectPropertyEdit;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.MarkingRuleEvaluator;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.search.ObjectSearchOutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ActionExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ActionExecutionService.class);
    private static final int MAX_TARGETS = 500;
    private static final Pattern PARAM_REF = Pattern.compile("\\{\\{\\s*([a-zA-Z][a-zA-Z0-9_.]*)\\s*}}");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final ActionMapper actionMapper;
    private final RuntimeMapper runtimeMapper;
    private final OntologyMapper ontologyMapper;
    private final ActionTypeService typeService;
    private final ActionEditOverlayService overlayService;
    private final ActionFkLinkSync fkLinkSync;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final MarkingRuleEvaluator markingRuleEvaluator;

    public ActionExecutionService(ActionMapper actionMapper,
                                  RuntimeMapper runtimeMapper,
                                  OntologyMapper ontologyMapper,
                                  ActionTypeService typeService,
                                  ActionEditOverlayService overlayService,
                                  ActionFkLinkSync fkLinkSync,
                                  ProjectAuthorizationService authorization,
                                  AuditEventService auditEventService,
                                  ObjectMapper objectMapper,
                                  DataAccessEvaluator dataAccessEvaluator,
                                  MarkingRuleEvaluator markingRuleEvaluator) {
        this.actionMapper = actionMapper;
        this.runtimeMapper = runtimeMapper;
        this.ontologyMapper = ontologyMapper;
        this.typeService = typeService;
        this.overlayService = overlayService;
        this.fkLinkSync = fkLinkSync;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.markingRuleEvaluator = markingRuleEvaluator;
    }

    /* ===== Execute ===== */

    @Transactional
    public ActionRunSummary execute(UUID projectId, UUID typeId, ExecuteActionRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_EXECUTE);
        UUID actorId = CurrentUserContext.requireUserId();

        if (request.requestId() == null || request.requestId().isBlank()) {
            throw new AppException("ACTION_PARAMS_INVALID", "requestId is required");
        }
        // idempotent replay: existing run for the same (project, requestId) is returned as-is
        ActionRun existing = actionMapper.findActionRunByRequest(projectId, request.requestId()).orElse(null);
        if (existing != null) {
            return toRunSummary(projectId, existing);
        }

        ActionType type = typeService.requireEnabledType(projectId, typeId);
        // WHONTO-38 Task 7：数据级校验放在幂等重放之后、任何新工作之前（重放返回既有 run 原样，不二次校验）
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, actorId);
        if (!profile.actionExecutable(type.getId())) {
            throw new AppException("ACTION_APPLY_FORBIDDEN", "Action type is not allowed for current user");
        }
        List<ParameterDefinition> schema = typeService.readJson(type.getParametersSchemaJson(),
                new TypeReference<List<ParameterDefinition>>() {
                });
        Map<String, Object> params = request.params() == null ? Map.of() : request.params();
        validateParams(schema, params);

        List<UUID> targetIds = resolveTargets(projectId, type, request);
        if (targetIds.isEmpty()) {
            throw new AppException("ACTION_TARGET_REQUIRED", "no target objects resolved");
        }
        if (targetIds.size() > MAX_TARGETS) {
            throw new AppException("ACTION_TARGET_LIMIT_EXCEEDED", "target objects exceed the limit of " + MAX_TARGETS);
        }
        // 目标实例必须真实存在：action_run_object_result.object_id 带 FK(REFERENCES object_record(id)),
        // 不校验会把 FK 违例抛给调用方（500 + SQL 细节泄漏）。objectSetId 解析出的成员本身来自实例表，无需重复校验。
        if (request.objectIds() != null && !request.objectIds().isEmpty()) {
            requireTargetObjectsExist(projectId, targetIds);
        }

        ActionRun run = new ActionRun();
        run.setId(UUID.randomUUID());
        run.setProjectId(projectId);
        run.setActionTypeId(type.getId());
        run.setRequestId(request.requestId());
        run.setStatus("RUNNING");
        run.setTargetObjectSetId(request.objectSetId());
        run.setRequestedBy(actorId);
        run.setStatsJson("{}");
        run.setStartedAt(LocalDateTime.now());
        run.setCreatedAt(LocalDateTime.now());
        try {
            actionMapper.insertActionRun(run);
        } catch (DuplicateKeyException exception) {
            // concurrent replay lost the race: return the winner
            ActionRun winner = actionMapper.findActionRunByRequest(projectId, request.requestId()).orElse(null);
            if (winner != null) {
                return toRunSummary(projectId, winner);
            }
            throw exception;
        }

        List<PropertyRule> rules = typeService.readJson(type.getPropertyRulesJson(),
                new TypeReference<List<PropertyRule>>() {
                });
        List<Precondition> preconditions = typeService.readJson(type.getPreconditionsJson(),
                new TypeReference<List<Precondition>>() {
                });

        // WHONTO-38 Task 7：循环前一次性批量装载目标对象 markings（空集防御由 targetIds 非空保证）
        Map<UUID, java.util.Set<UUID>> markingsByObject = loadObjectMarkings(projectId, targetIds);

        int succeeded = 0;
        int failed = 0;
        int skipped = 0;
        List<ObjectRecord> changedRecords = new ArrayList<>();
        for (UUID objectId : targetIds) {
            String error = applyToObject(projectId, run, type, objectId, rules, preconditions, params, actorId,
                    profile, markingsByObject.getOrDefault(objectId, java.util.Set.of()), changedRecords);
            if (error == null) {
                succeeded++;
            } else if ("OBJECT_NOT_VISIBLE".equals(error)) {
                skipped++;
            } else {
                failed++;
            }
        }

        // 状态语义（WHONTO-38 Task 7 增补 skipped 计数）：
        //  - 全部成功（无 skip 无 fail）→ SUCCEEDED（与旧逻辑一致）
        //  - 有失败且无一成功、无跳过 → FAILED（与旧逻辑一致）
        //  - 其余混合结果（含任何授权跳过：skipped>0 时未全覆盖即不算全成功；全跳过也归 PARTIAL，
        //    因授权跳过不同于业务失败）→ PARTIAL
        String status;
        if (skipped == 0 && failed == 0) {
            status = "SUCCEEDED";
        } else if (succeeded == 0 && failed > 0 && skipped == 0) {
            status = "FAILED";
        } else {
            status = "PARTIAL";
        }
        ObjectNode stats = objectMapper.createObjectNode();
        stats.put("succeeded", succeeded);
        stats.put("failed", failed);
        stats.put("skipped", skipped);
        stats.put("total", targetIds.size());
        actionMapper.finishActionRun(projectId, run.getId(), status, stats.toString(), null, null, LocalDateTime.now());

        // WHONTO-38 Task 7：变更行触发 marking 规则重评估（source=RULE UPSERT）
        markingRuleEvaluator.evaluateForObjects(projectId, type.getTargetObjectTypeId(), changedRecords);

        // side effects: one outbox row per declared webhook, payload rendered now (enqueue-time finalization)
        List<WebhookSideEffect> webhooks = typeService.readJson(type.getSideEffectsJson(),
                new TypeReference<List<WebhookSideEffect>>() {
                });
        LocalDateTime now = LocalDateTime.now();
        for (WebhookSideEffect webhook : webhooks) {
            ActionSideEffect effect = new ActionSideEffect();
            effect.setId(UUID.randomUUID());
            effect.setProjectId(projectId);
            effect.setActionRunId(run.getId());
            effect.setDeliveryType("WEBHOOK");
            effect.setPayloadJson(renderPayload(webhook, projectId, type, run, targetIds, params, stats));
            effect.setStatus("PENDING");
            effect.setAttempts(0);
            effect.setMaxAttempts(8);
            effect.setNextAttemptAt(now);
            effect.setCreatedAt(now);
            actionMapper.insertActionSideEffect(effect);
        }

        auditEventService.record(projectId, actorId, "ACTION_EXECUTED", "ACTION_RUN",
                run.getId().toString(),
                auditExecutionPayload(type, run, targetIds.size(), succeeded, failed, skipped));

        return getRun(projectId, run.getId());
    }

    /**
     * Applies one object's evaluation: row lock → type match → preconditions → edits → effective recompute.
     * WHONTO-38 Task 7：进入业务校验前先做数据级判定（行可见 → 属性可写），全部通过才开始任何变更。
     * Returns null on success or an error code for the per-object result row.
     */
    private String applyToObject(UUID projectId,
                                 ActionRun run,
                                 ActionType type,
                                 UUID objectId,
                                 List<PropertyRule> rules,
                                 List<Precondition> preconditions,
                                 Map<String, Object> params,
                                 UUID actorId,
                                 DataAccessProfile profile,
                                 java.util.Set<UUID> rowMarkingIds,
                                 List<ObjectRecord> changedRecords) {
        ActionRunObjectResult result = new ActionRunObjectResult();
        result.setId(UUID.randomUUID());
        result.setProjectId(projectId);
        result.setActionRunId(run.getId());
        result.setObjectId(objectId);
        result.setCreatedAt(LocalDateTime.now());

        // a) 行不可见（标记不在 clearance 内）→ SKIPPED；消息固定，不回显对象身份
        if (!RowVisibilityFilter.visible(rowMarkingIds, profile)) {
            result.setStatus("SKIPPED");
            result.setErrorCode("OBJECT_NOT_VISIBLE");
            result.setErrorMessage("object not visible to current user");
            actionMapper.insertActionRunObjectResult(result);
            return result.getErrorCode();
        }

        // b) propertyRules 写入任一 Edit-DENY 属性 → 整单拒绝（先查全部规则，不部分执行）
        for (PropertyRule rule : rules) {
            if (rule.propertyId() != null && !profile.propertyEditable(rule.propertyId())) {
                result.setStatus("FAILED");
                result.setErrorCode("PROPERTY_EDIT_FORBIDDEN");
                result.setErrorMessage("property edit is not allowed for current user");
                actionMapper.insertActionRunObjectResult(result);
                return result.getErrorCode();
            }
        }

        ObjectRecord record = runtimeMapper.findObjectForUpdateById(projectId, objectId).orElse(null);
        if (record == null) {
            result.setStatus("FAILED");
            result.setErrorCode("ACTION_OBJECT_NOT_FOUND");
            result.setErrorMessage("object not found");
            actionMapper.insertActionRunObjectResult(result);
            return result.getErrorCode();
        }
        if (!record.getObjectTypeId().equals(type.getTargetObjectTypeId())) {
            result.setStatus("FAILED");
            result.setErrorCode("ACTION_OBJECT_TYPE_MISMATCH");
            result.setErrorMessage("object type differs from action target type");
            actionMapper.insertActionRunObjectResult(result);
            return result.getErrorCode();
        }

        String preconditionError = evaluatePreconditions(preconditions, record.getEffectiveProperties());
        if (preconditionError != null) {
            result.setStatus("FAILED");
            result.setErrorCode("ACTION_PRECONDITION_FAILED");
            result.setErrorMessage(preconditionError);
            actionMapper.insertActionRunObjectResult(result);
            return result.getErrorCode();
        }

        // insert edit rows and recompute effective
        LocalDateTime now = LocalDateTime.now();
        int applied = 0;
        for (PropertyRule rule : rules) {
            ObjectPropertyEdit edit = new ObjectPropertyEdit();
            edit.setId(UUID.randomUUID());
            edit.setProjectId(projectId);
            edit.setObjectId(objectId);
            edit.setPropertyId(rule.propertyId());
            edit.setPropertyCode(rule.propertyCode());
            edit.setActionRunId(run.getId());
            edit.setValueJson(renderValue(rule, params, actorId));
            edit.setStatus("ACTIVE");
            edit.setAppliedObjectVersion(record.getObjectVersion());
            edit.setCreatedAt(now);
            actionMapper.insertObjectPropertyEdit(edit);
            applied++;
        }

        List<ObjectPropertyEdit> activeEdits = actionMapper.findActiveObjectPropertyEdits(projectId, objectId);
        ActionEditOverlayService.MergeResult merged = overlayService.merge(record.getBaseProperties(), activeEdits);

        String before = record.getEffectiveProperties();
        boolean effectiveChanged = !java.util.Objects.equals(merged.effectiveJson(), before);
        if (effectiveChanged) {
            record.setEffectiveProperties(merged.effectiveJson());
            record.setContentHash(merged.contentHash());
            record.setObjectVersion(record.getObjectVersion() + 1);
            record.setUpdatedAt(now);
            if (runtimeMapper.updateObjectRecord(record) != 1) {
                throw new AppException("ACTION_PUBLISH_CONFLICT", "object changed during action execution");
            }
            enqueueSearch(record, now);
            writeChangeLog(run, record, before, merged.effectiveJson(), "UPDATED", now);
        }
        // unchanged edits are still recorded as SUCCESS with no version bump;
        // effective change or not, the run touched the object → participate in rule re-evaluation
        changedRecords.add(record);

        // FK-edit semantics: editing a foreign-key property also maintains the link.
        // After the overlay merge, sync FK-backed object links for every FK property
        // the effective state references (upsert when resolvable, remove when cleared).
        fkLinkSync.run(run.getId(), record, merged.effectiveJson(), now);

        result.setStatus("SUCCEEDED");
        result.setAppliedEditCount(applied);
        actionMapper.insertActionRunObjectResult(result);
        return null;
    }

    private String evaluatePreconditions(List<Precondition> preconditions, String effectiveProperties) {
        if (preconditions.isEmpty()) {
            return null;
        }
        JsonNode effective;
        try {
            effective = objectMapper.readTree(effectiveProperties == null ? "{}" : effectiveProperties);
        } catch (Exception exception) {
            return "effective properties are not valid JSON";
        }
        for (Precondition precondition : preconditions) {
            JsonNode actual = effective.get(precondition.propertyCode());
            switch (precondition.operator()) {
                case "NOT_NULL" -> {
                    if (actual == null || actual.isNull()) {
                        return precondition.propertyCode() + " is null";
                    }
                }
                case "EQ" -> {
                    if (actual == null || !textOf(actual).equals(precondition.value())) {
                        return precondition.propertyCode() + " != " + precondition.value();
                    }
                }
                case "NE" -> {
                    if (actual != null && textOf(actual).equals(precondition.value())) {
                        return precondition.propertyCode() + " == " + precondition.value();
                    }
                }
                default -> {
                    return "unsupported operator " + precondition.operator();
                }
            }
        }
        return null;
    }

    private String renderValue(PropertyRule rule, Map<String, Object> params, UUID actorId) {
        try {
            ObjectNode value = objectMapper.createObjectNode();
            switch (rule.valueSource()) {
                case "PARAM" -> {
                    Object param = params.get(rule.paramName());
                    value.putPOJO("v", param);
                }
                case "STATIC" -> value.put("v", rule.staticValue());
                case "CURRENT_USER" -> value.put("v", actorId.toString());
                case "SUBMIT_TIME" -> value.put("v", LocalDateTime.now().format(TIME_FORMAT));
                default -> throw new AppException("ACTION_TYPE_INVALID", "unsupported value source " + rule.valueSource());
            }
            // store scalar directly so overlay merge keeps the raw value
            JsonNode inner = value.get("v");
            return objectMapper.writeValueAsString(inner == null ? objectMapper.nullNode() : inner);
        } catch (AppException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AppException("ACTION_TYPE_INVALID", "value is not serializable");
        }
    }

    private String renderPayload(WebhookSideEffect webhook,
                                 UUID projectId,
                                 ActionType type,
                                 ActionRun run,
                                 List<UUID> targetIds,
                                 Map<String, Object> params,
                                 JsonNode stats) {
        Map<String, String> context = new LinkedHashMap<>();
        context.put("projectId", projectId.toString());
        context.put("actionTypeId", type.getId().toString());
        context.put("actionRunId", run.getId().toString());
        context.put("requestId", run.getRequestId());
        context.put("executedAt", LocalDateTime.now().format(TIME_FORMAT));
        Map<String, String> jsonVariables = new LinkedHashMap<>();
        jsonVariables.put("objectIdsJson", toJson(targetIds));
        jsonVariables.put("paramsJson", toJson(params));
        jsonVariables.put("statsJson", stats.toString());

        String template = webhook.payloadTemplate();
        if (template == null || template.isBlank()) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("event", webhook.event());
            payload.put("projectId", projectId.toString());
            payload.put("actionTypeId", type.getId().toString());
            payload.put("actionRunId", run.getId().toString());
            payload.put("requestId", run.getRequestId());
            payload.set("objectIds", toJsonNode(targetIds));
            payload.set("stats", stats.deepCopy());
            payload.put("executedAt", LocalDateTime.now().format(TIME_FORMAT));
            return payload.toString();
        }
        Matcher matcher = PARAM_REF.matcher(template);
        StringBuilder rendered = new StringBuilder();
        while (matcher.find()) {
            String reference = matcher.group(1);
            String replacement;
            if (reference.startsWith("params.")) {
                Object param = params.get(reference.substring("params.".length()));
                replacement = param == null ? matcher.group(0) : String.valueOf(param);
            } else if (jsonVariables.containsKey(reference)) {
                replacement = jsonVariables.get(reference);
            } else if (context.containsKey(reference)) {
                replacement = context.get(reference);
            } else {
                replacement = matcher.group(0);
            }
            matcher.appendReplacement(rendered, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    /* ===== Revert ===== */

    @Transactional
    public RevertSummary revert(UUID projectId, UUID runId) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_EXECUTE);
        UUID actorId = CurrentUserContext.requireUserId();
        ActionRun run = requireRun(projectId, runId);
        if ("RUNNING".equals(run.getStatus()) || "PENDING".equals(run.getStatus())) {
            throw new AppException("ACTION_REVERT_UNSUPPORTED_STATE", "run is still running");
        }

        // WHONTO-38 Task 7：revert 同一套数据级校验（PROJECT_ADMIN 豁免保证恢复通道可用）。
        // 撤销 undo 也是一次属性写入：动作类型 Apply-DENY → 403，行不可见/属性 Edit-DENY 的对象跳过。
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, actorId);
        if (!profile.actionExecutable(run.getActionTypeId())) {
            throw new AppException("ACTION_APPLY_FORBIDDEN", "Action type is not allowed for current user");
        }

        List<UUID> objectIds = actionMapper.findObjectIdsByRunEdits(projectId, runId);
        Map<UUID, java.util.Set<UUID>> markingsByObject = loadObjectMarkings(projectId, objectIds);
        // 该 run 实际写入过哪些属性（仍 ACTIVE 的 edit），用于逐对象 Edit-DENY 校验
        Map<UUID, List<UUID>> editedPropertiesByObject = new HashMap<>();
        for (ObjectPropertyEdit edit : actionMapper.findObjectPropertyEditsByRun(projectId, runId)) {
            if (!"ACTIVE".equals(edit.getStatus()) || edit.getPropertyId() == null) {
                continue;
            }
            editedPropertiesByObject.computeIfAbsent(edit.getObjectId(), ignored -> new ArrayList<>())
                    .add(edit.getPropertyId());
        }

        List<UUID> allowedIds = new ArrayList<>();
        for (UUID objectId : objectIds) {
            boolean visible = RowVisibilityFilter.visible(
                    markingsByObject.getOrDefault(objectId, java.util.Set.of()), profile);
            boolean editable = editedPropertiesByObject.getOrDefault(objectId, List.of()).stream()
                    .allMatch(profile::propertyEditable);
            if (visible && editable) {
                allowedIds.add(objectId);
            }
        }

        LocalDateTime now = LocalDateTime.now();
        if (!allowedIds.isEmpty()) {
            actionMapper.markObjectPropertyEditsRevertedForObjects(projectId, runId, allowedIds, now);
        }

        int reverted = 0;
        List<ObjectRecord> changedRecords = new ArrayList<>();
        for (UUID objectId : allowedIds) {
            ObjectRecord record = runtimeMapper.findObjectForUpdateById(projectId, objectId).orElse(null);
            if (record == null) {
                continue;
            }
            List<ObjectPropertyEdit> remaining = actionMapper.findActiveObjectPropertyEdits(projectId, objectId);
            ActionEditOverlayService.MergeResult merged = overlayService.merge(record.getBaseProperties(), remaining);
            String before = record.getEffectiveProperties();
            boolean effectiveChanged = !java.util.Objects.equals(merged.effectiveJson(), before);
            if (effectiveChanged) {
                record.setEffectiveProperties(merged.effectiveJson());
                record.setContentHash(merged.contentHash());
                record.setObjectVersion(record.getObjectVersion() + 1);
                record.setUpdatedAt(now);
                if (runtimeMapper.updateObjectRecord(record) != 1) {
                    throw new AppException("ACTION_PUBLISH_CONFLICT", "object changed during revert");
                }
                enqueueSearch(record, now);
                writeChangeLog(run, record, before, merged.effectiveJson(), "REVERTED", now);
                changedRecords.add(record);
            }
            // FK maintenance is state-driven: re-sync links against the post-revert
            // effective state (removes action-created links, restores prior references)
            fkLinkSync.run(run.getId(), record, merged.effectiveJson(), now);
            reverted++;
        }

        // 撤销同样改变 effective 状态 → 变更行触发 marking 规则重评估（只增不撤，语义与 execute 一致）
        if (!changedRecords.isEmpty()) {
            ActionType revertedType = actionMapper.findActionType(projectId, run.getActionTypeId()).orElse(null);
            if (revertedType != null) {
                markingRuleEvaluator.evaluateForObjects(projectId, revertedType.getTargetObjectTypeId(), changedRecords);
            }
        }

        auditEventService.record(projectId, actorId, "ACTION_REVERTED", "ACTION_RUN",
                runId.toString(), "{\"objects\":" + allowedIds.size() + "}");
        return new RevertSummary(runId, run.getStatus(), reverted, allowedIds);
    }

    /* ===== Queries ===== */

    public ActionRunPage pageRuns(UUID projectId, String q, int page, int size) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        String keyword = ActionTypeService.normalizeKeyword(q);
        long total = actionMapper.countActionRuns(projectId, keyword);
        long offset = ActionTypeService.pageOffset(page, size);
        List<ActionRunSummary> items = actionMapper.findActionRuns(projectId, keyword, size, offset).stream()
                .map(run -> toRunSummary(projectId, run))
                .toList();
        return new ActionRunPage(items, page, size, total, ActionTypeService.totalPages(total, size));
    }

    public ActionRunSummary getRun(UUID projectId, UUID runId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return toRunSummary(projectId, requireRun(projectId, runId));
    }

    public List<SideEffectSummary> listSideEffects(UUID projectId, UUID runId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        requireRun(projectId, runId);
        return actionMapper.findActionSideEffectsByRun(projectId, runId).stream()
                .map(this::toSideEffectSummary)
                .toList();
    }

    @Transactional
    public SideEffectSummary retrySideEffect(UUID projectId, UUID runId, UUID effectId) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_EXECUTE);
        requireRun(projectId, runId);
        ActionSideEffect effect = actionMapper.findActionSideEffect(projectId, effectId)
                .orElseThrow(() -> new AppException("ACTION_SIDE_EFFECT_NOT_FOUND", "side effect not found"));
        if (!effect.getActionRunId().equals(runId)) {
            throw new AppException("ACTION_SIDE_EFFECT_NOT_FOUND", "side effect does not belong to run");
        }
        if (!"DEAD".equals(effect.getStatus()) && !"REJECTED".equals(effect.getStatus())) {
            throw new AppException("ACTION_SIDE_EFFECT_RETRY_UNSUPPORTED",
                    "only DEAD or REJECTED side effects can be retried");
        }
        if (actionMapper.resetActionSideEffect(projectId, effectId) != 1) {
            throw new AppException("ACTION_SIDE_EFFECT_RETRY_UNSUPPORTED", "side effect state changed concurrently");
        }
        return toSideEffectSummary(actionMapper.findActionSideEffect(projectId, effectId).orElseThrow());
    }

    /* ===== Helpers ===== */

    private void validateParams(List<ParameterDefinition> schema, Map<String, Object> params) {
        java.util.Set<String> allowed = new java.util.HashSet<>();
        for (ParameterDefinition definition : schema) {
            allowed.add(definition.name());
            Object value = params.get(definition.name());
            if (definition.required() && (value == null || String.valueOf(value).isBlank())) {
                throw new AppException("ACTION_PARAMS_INVALID", "missing required parameter: " + definition.name());
            }
            if (value == null) {
                continue;
            }
            switch (definition.type()) {
                case "number" -> {
                    if (!(value instanceof Number) && !String.valueOf(value).matches("-?\\d+(\\.\\d+)?")) {
                        throw new AppException("ACTION_PARAMS_INVALID",
                                "parameter " + definition.name() + " must be a number");
                    }
                }
                case "boolean" -> {
                    if (!(value instanceof Boolean) && !List.of("true", "false").contains(String.valueOf(value))) {
                        throw new AppException("ACTION_PARAMS_INVALID",
                                "parameter " + definition.name() + " must be a boolean");
                    }
                }
                case "enum" -> {
                    if (!definition.enumValues().contains(String.valueOf(value))) {
                        throw new AppException("ACTION_PARAMS_INVALID",
                                "parameter " + definition.name() + " must be one of " + definition.enumValues());
                    }
                }
                default -> {
                    // string: any textual value accepted
                }
            }
        }
        for (String key : params.keySet()) {
            if (!allowed.contains(key)) {
                throw new AppException("ACTION_PARAMS_INVALID", "unknown parameter: " + key);
            }
        }
    }

    private List<UUID> resolveTargets(UUID projectId, ActionType type, ExecuteActionRequest request) {
        List<UUID> targets = new ArrayList<>();
        if (request.objectIds() != null && !request.objectIds().isEmpty()) {
            targets.addAll(request.objectIds());
        } else if (request.objectSetId() != null) {
            runtimeMapper.findActiveObjectSetMembers(projectId, request.objectSetId(), MAX_TARGETS + 1, 0)
                    .forEach(record -> targets.add(record.getId()));
        }
        return targets;
    }

    /**
     * 显式传入的 objectIds 执行前校验存在（含软删），缺失即整单拒绝：
     * 业务错误码 ACTION_OBJECT_NOT_FOUND（HTTP 400 / MCP isError 可自纠错），
     * 不再把外键约束违例的原始 SQL 报错抛给调用方。
     */
    private void requireTargetObjectsExist(UUID projectId, List<UUID> targetIds) {
        java.util.Set<UUID> found = runtimeMapper.findObjectsByIds(projectId, targetIds).stream()
                .map(com.mgdaas.whartonto.runtime.model.ObjectRecord::getId)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
        List<UUID> missing = targetIds.stream().filter(id -> !found.contains(id)).distinct().toList();
        if (!missing.isEmpty()) {
            throw new AppException("ACTION_OBJECT_NOT_FOUND",
                    "target objects not found: " + missing.stream().limit(5).toList());
        }
    }

    /**
     * WHONTO-38 Task 7：批量装载对象标记（一次查询）。
     * 调用方已保证 objectIds 非空（execute 的 targetIds 上游校验、revert 来自 edit 行 DISTINCT）。
     */
    private Map<UUID, java.util.Set<UUID>> loadObjectMarkings(UUID projectId, List<UUID> objectIds) {
        Map<UUID, java.util.Set<UUID>> markingsByObject = new HashMap<>();
        if (objectIds == null || objectIds.isEmpty()) {
            return markingsByObject;
        }
        for (ObjectMarking marking : runtimeMapper.findObjectMarkings(projectId, objectIds)) {
            markingsByObject.computeIfAbsent(marking.getObjectRecordId(), ignored -> new java.util.HashSet<>())
                    .add(marking.getMarkingId());
        }
        return markingsByObject;
    }

    private void enqueueSearch(ObjectRecord record, LocalDateTime now) {
        ObjectSearchOutboxEvent event = new ObjectSearchOutboxEvent();
        event.setId(UUID.randomUUID());
        event.setProjectId(record.getProjectId());
        event.setObjectRecordId(record.getId());
        event.setObjectVersion(record.getObjectVersion());
        event.setOperation("UPSERT");
        event.setAttemptCount(0);
        event.setNextRetryAt(now);
        event.setCreatedAt(now);
        event.setUpdatedAt(now);
        runtimeMapper.insertObjectSearchOutbox(event);
    }

    private void writeChangeLog(ActionRun run, ObjectRecord record, String before, String after,
                                String changeType, LocalDateTime now) {
        var change = new com.mgdaas.whartonto.runtime.model.ObjectChangeLog();
        change.setId(UUID.randomUUID());
        change.setEventId(UUID.nameUUIDFromBytes(("action:" + run.getId() + ":" + record.getId() + ":" + changeType).getBytes()));
        change.setSourceRunId(run.getId());
        change.setObjectRecordId(record.getId());
        change.setObjectVersion(record.getObjectVersion());
        change.setChangeType(changeType);
        change.setBeforeJson(before);
        change.setAfterJson(after);
        change.setSource("ACTION");
        change.setCreatedAt(now);
        runtimeMapper.insertObjectChangeLog(change);
    }

    private ActionRun requireRun(UUID projectId, UUID runId) {
        return actionMapper.findActionRun(projectId, runId)
                .orElseThrow(() -> new AppException("ACTION_RUN_NOT_FOUND", "action run not found"));
    }

    private String textOf(JsonNode node) {
        return node.isValueNode() ? node.asText() : node.toString();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new AppException("ACTION_TYPE_INVALID", "value is not serializable");
        }
    }

    private JsonNode toJsonNode(Object value) {
        return objectMapper.valueToTree(value);
    }

    private String auditExecutionPayload(ActionType type, ActionRun run, int total, int succeeded, int failed,
                                         int skipped) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("actionTypeId", type.getId().toString());
        payload.put("actionTypeCode", type.getCode());
        payload.put("requestId", run.getRequestId());
        payload.put("total", total);
        payload.put("succeeded", succeeded);
        payload.put("failed", failed);
        payload.put("skipped", skipped);
        return payload.toString();
    }

    ActionRunSummary toRunSummary(UUID projectId, ActionRun run) {
        ActionType type = actionMapper.findActionType(projectId, run.getActionTypeId()).orElse(null);
        List<ActionRunObjectResult> results = actionMapper.findActionRunObjectResults(projectId, run.getId());
        List<ActionSideEffect> effects = actionMapper.findActionSideEffectsByRun(projectId, run.getId());
        List<ObjectPropertyEdit> runEdits = actionMapper.findObjectPropertyEditsByRun(projectId, run.getId());
        // reverted = the run applied edits at some point and every edit row is now REVERTED
        boolean reverted = !runEdits.isEmpty()
                && runEdits.stream().allMatch(edit -> "REVERTED".equals(edit.getStatus()));

        Map<UUID, String> primaryKeys = new HashMap<>();
        if (!results.isEmpty()) {
            List<UUID> resultObjectIds = results.stream().map(ActionRunObjectResult::getObjectId).toList();
            for (ObjectRecord record : runtimeMapper.findObjectsByIds(projectId, resultObjectIds)) {
                primaryKeys.put(record.getId(), record.getPrimaryKey());
            }
        }

        int succeeded = 0;
        int failed = 0;
        List<ObjectResultSummary> objectSummaries = new ArrayList<>();
        for (ActionRunObjectResult result : results) {
            if ("SUCCEEDED".equals(result.getStatus())) {
                succeeded++;
            } else if ("FAILED".equals(result.getStatus())) {
                failed++;
            }
            objectSummaries.add(new ObjectResultSummary(
                    result.getObjectId(),
                    // SKIPPED 行不可见于执行者：不回显业务主键（findObjectsByIds 不过滤可见性，主键在此脱敏）
                    "SKIPPED".equals(result.getStatus()) ? null : primaryKeys.get(result.getObjectId()),
                    result.getStatus(),
                    result.getErrorCode(),
                    result.getErrorMessage(),
                    result.getAppliedEditCount()
            ));
        }

        return new ActionRunSummary(
                run.getId(),
                run.getActionTypeId(),
                type == null ? null : type.getName(),
                run.getRequestId(),
                run.getStatus(),
                run.getTargetObjectSetId() == null ? "OBJECT_SELECTION" : "OBJECT_SET",
                results.size(),
                succeeded,
                failed,
                run.getRequestedBy() == null ? null : run.getRequestedBy().toString(),
                run.getErrorCode(),
                run.getErrorMessage(),
                run.getStartedAt() == null ? null : run.getStartedAt().toString(),
                run.getFinishedAt() == null ? null : run.getFinishedAt().toString(),
                reverted,
                objectSummaries,
                effects.stream().map(this::toSideEffectSummary).toList()
        );
    }

    private SideEffectSummary toSideEffectSummary(ActionSideEffect effect) {
        // derive method from payload side effect json is not stored per row; method reported via payload context
        return new SideEffectSummary(
                effect.getId(),
                effect.getDeliveryType(),
                null,
                effect.getStatus(),
                effect.getAttempts(),
                effect.getMaxAttempts(),
                effect.getNextAttemptAt() == null ? null : effect.getNextAttemptAt().toString(),
                effect.getLastError(),
                effect.getDispatchedAt() == null ? null : effect.getDispatchedAt().toString(),
                effect.getPayloadJson()
        );
    }
}
