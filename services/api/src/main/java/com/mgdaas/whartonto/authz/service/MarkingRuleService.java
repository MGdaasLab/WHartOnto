package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.BackfillResult;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingRuleRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingRuleUpdateRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingRuleView;
import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.MarkingRule;
import com.mgdaas.whartonto.common.error.AppException;import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * WHONTO-38 Task 9：marking 规则管理 + 回填。
 *
 * <p>condition 校验复用 {@link com.mgdaas.whartonto.runtime.query.ObjectQueryValidator} 的
 * 结构规则（kind/operator/children/value 形状与 DSL 操作符集合）；属性引用额外校验属于目标类型。
 * condition=null 表示恒真规则（命中该类型全部行）。
 *
 * <p>回填按 id 游标分批（批 500）遍历该类型全部未删除行，逐批走
 * {@link MarkingRuleEvaluator#evaluateForObjectsWithCounts}（复用 Task 7 的插入 + MANUAL 守卫），
 * matched = 本规则条件命中行数、applied = 实际新增打标行数（既有 MANUAL/RULE 行原样保留，
 * 不重复计数——回填幂等，二次回填 matched 不再恒为 0）。
 */
@Service
public class MarkingRuleService {

    static final int BACKFILL_BATCH_SIZE = 500;

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final Set<String> GROUP_OPERATORS = Set.of("AND", "OR", "NOT");
    private static final Set<String> PREDICATE_OPERATORS = Set.of(
            "EQ", "NE", "GT", "GTE", "LT", "LTE", "CONTAINS", "IN", "EXISTS"
    );
    private static final Set<String> COMPARABLE_TYPES = Set.of(
            "integer", "long", "number", "decimal", "float", "double", "date", "datetime", "timestamp"
    );
    private static final Set<String> CONTAINS_TYPES = Set.of("string", "text", "enum");
    private static final int MAX_DEPTH = 4;
    private static final int MAX_PREDICATES = 50;
    private static final int MAX_CHILDREN = 20;

    private final DataPermissionMapper mapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final DataAccessEvaluator evaluator;
    private final MarkingRuleEvaluator markingRuleEvaluator;
    private final MarkingCatalogService markingCatalogService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public MarkingRuleService(DataPermissionMapper mapper,
                              OntologyMapper ontologyMapper,
                              ProjectAuthorizationService authorization,
                              AuditEventService auditEventService,
                              DataAccessEvaluator evaluator,
                              MarkingRuleEvaluator markingRuleEvaluator,
                              MarkingCatalogService markingCatalogService,
                              com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.ontologyMapper = ontologyMapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.evaluator = evaluator;
        this.markingRuleEvaluator = markingRuleEvaluator;
        this.markingCatalogService = markingCatalogService;
        this.objectMapper = objectMapper;
    }

    public List<MarkingRuleView> list(UUID projectId) {
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        return mapper.findRulesByProject(projectId).stream()
                .map(rule -> toView(rule, null))
                .toList();
    }

    /** condition（QueryExpression）→ 可读摘要；恒真返回「恒真」，解析失败返回原始 JSON。 */
    private String readableSummary(UUID projectId, MarkingRule rule) {
        QueryExpression expression = parseCondition(rule.getConditionJson());
        if (expression == null) {
            return "恒真（匹配全部行）";
        }
        String described = ConditionExpressionDescriber.describe(expression, propertyDisplayNames(projectId, rule.getObjectTypeId()));
        return described == null ? rule.getConditionJson() : described;
    }

    private QueryExpression parseCondition(String conditionJson) {
        if (conditionJson == null || conditionJson.isBlank() || "null".equals(conditionJson)) {
            return null;
        }
        try {
            return objectMapper.readValue(conditionJson, QueryExpression.class);
        } catch (Exception exception) {
            return null;
        }
    }

    private Map<String, String> propertyDisplayNames(UUID projectId, UUID objectTypeId) {
        Map<String, String> names = new LinkedHashMap<>();
        for (OntologyProperty property : ontologyMapper.findProperties(projectId, objectTypeId)) {
            names.put(property.getCode(), property.getName());
        }
        return names;
    }

    @Transactional
    public MarkingRuleView create(UUID projectId, MarkingRuleRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        String name = request.name().trim();
        if (mapper.findRuleByName(projectId, name) != null) {
            throw new AppException("MARKING_RULE_NAME_EXISTS", "Marking rule name already exists: " + name);
        }
        if (ontologyMapper.findObjectType(projectId, request.objectTypeId()).isEmpty()) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found: " + request.objectTypeId());
        }
        markingCatalogService.requireReferencedMarking(projectId, request.markingId());

        String conditionJson = validatedConditionJson(projectId, request.objectTypeId(), request.condition());
        MarkingRule rule = new MarkingRule();
        rule.setId(UUID.randomUUID());
        rule.setProjectId(projectId);
        rule.setName(name);
        rule.setObjectTypeId(request.objectTypeId());
        rule.setMarkingId(request.markingId());
        rule.setConditionJson(conditionJson);
        rule.setEnabled(request.enabled() == null || request.enabled());
        rule.setCreatedBy(actorId);
        rule.setUpdatedBy(actorId);
        rule.setCreatedAt(LocalDateTime.now());
        rule.setUpdatedAt(rule.getCreatedAt());
        mapper.insertRule(rule);
        auditEventService.record(projectId, actorId, "MARKING_RULE_CREATED", "marking_rule",
                rule.getId().toString(), payload("name", name, "markingId", request.markingId(),
                        "condition", readableSummary(projectId, rule)));
        // 与 update/delete 一致：所有写操作后失效 profile 缓存
        evaluator.evictProject(projectId);
        return toView(rule, null);
    }

    @Transactional
    public MarkingRuleView update(UUID projectId, UUID ruleId, MarkingRuleUpdateRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        MarkingRule rule = requireRule(projectId, ruleId);
        String name = request.name() == null ? rule.getName() : request.name().trim();
        if (request.name() != null && !name.equals(rule.getName())
                && mapper.findRuleByName(projectId, name) != null) {
            throw new AppException("MARKING_RULE_NAME_EXISTS", "Marking rule name already exists: " + name);
        }
        UUID objectTypeId = request.objectTypeId() == null ? rule.getObjectTypeId() : request.objectTypeId();
        UUID markingId = request.markingId() == null ? rule.getMarkingId() : request.markingId();
        if (!objectTypeId.equals(rule.getObjectTypeId())
                && ontologyMapper.findObjectType(projectId, objectTypeId).isEmpty()) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found: " + objectTypeId);
        }
        if (!markingId.equals(rule.getMarkingId())) {
            markingCatalogService.requireReferencedMarking(projectId, markingId);
        }
        Boolean enabled = request.enabled() == null ? rule.getEnabled() : request.enabled();

        // condition 未提供 → 保持原值（恒真规则在创建时以 condition=null 表达；
        // PATCH 语义为部分更新，清空场景交由全量 PUT 语义的 create 替代）
        String conditionJson = request.condition() == null
                ? rule.getConditionJson()
                : validatedConditionJson(projectId, objectTypeId, request.condition());
        mapper.updateRule(projectId, ruleId, name, objectTypeId, markingId, conditionJson, enabled);
        MarkingRule updated = requireRule(projectId, ruleId);
        auditEventService.record(projectId, actorId, "MARKING_RULE_UPDATED", "marking_rule",
                ruleId.toString(), payload("name", name, "enabled", enabled,
                        "condition", readableSummary(projectId, updated)));
        evaluator.evictProject(projectId);
        return toView(updated, null);
    }

    @Transactional
    public void delete(UUID projectId, UUID ruleId) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        MarkingRule rule = requireRule(projectId, ruleId);
        mapper.deleteRule(projectId, ruleId);
        auditEventService.record(projectId, actorId, "MARKING_RULE_DELETED", "marking_rule",
                ruleId.toString(), payload("name", rule.getName()));
        evaluator.evictProject(projectId);
    }

    /**
     * 全量回填：id 游标分批遍历该类型行，评估全部 enabled 规则（不只本规则——与写路径同一入口），
     * 一次审计汇总。matched = 本规则条件命中行数（与既有标记无关），applied = 实际新增打标行数
     * （WHONTO 缺陷修正：原 matched 取行数前后差，二次回填恒为 0、误导排查）。
     */
    @Transactional
    public BackfillResult backfill(UUID projectId, UUID ruleId) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        MarkingRule rule = requireRule(projectId, ruleId);
        if (ontologyMapper.findObjectType(projectId, rule.getObjectTypeId()).isEmpty()) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found: " + rule.getObjectTypeId());
        }

        long evaluated = 0;
        long matched = 0;
        long applied = 0;
        UUID afterId = null;
        while (true) {
            List<ObjectRecord> batch = mapper.findObjectRecordsAfter(
                    projectId, rule.getObjectTypeId(), afterId, BACKFILL_BATCH_SIZE);
            if (batch.isEmpty()) {
                break;
            }
            MarkingRuleEvaluator.BackfillEvaluation evaluation = markingRuleEvaluator
                    .evaluateForObjectsWithCounts(projectId, rule.getObjectTypeId(), batch, ruleId);
            evaluated += batch.size();
            matched += evaluation.matchedRules();
            applied += evaluation.appliedMarkings();
            afterId = batch.get(batch.size() - 1).getId();
            if (batch.size() < BACKFILL_BATCH_SIZE) {
                break;
            }
        }

        auditEventService.record(projectId, actorId, "MARKING_RULE_BACKFILL_RUN", "marking_rule",
                ruleId.toString(), payload("name", rule.getName(),
                        "condition", readableSummary(projectId, rule),
                        "evaluated", evaluated, "matched", matched, "applied", applied));
        evaluator.evictProject(projectId);
        return new BackfillResult(ruleId, evaluated, matched, applied);
    }

    MarkingRule requireRule(UUID projectId, UUID ruleId) {
        MarkingRule rule = mapper.findRule(projectId, ruleId);
        if (rule == null) {
            throw new AppException("MARKING_RULE_NOT_FOUND", "Marking rule not found: " + ruleId);
        }
        return rule;
    }

    /**
     * 结构校验（与 ObjectQueryValidator 同规则：GROUP/AND,OR,NOT/children、PREDICATE/操作符集合/
     * 值形状/深度/谓词数）+ 属性属于该类型 + 类型化操作符检查。
     * null 输入 → JSON null 字面量（列 NOT NULL；求值端 readValue("null")=null → 恒真）。
     */
    private String validatedConditionJson(UUID projectId, UUID objectTypeId, JsonNode condition) {
        if (condition == null || condition.isNull()) {
            return "null";
        }
        QueryExpression expression;
        try {
            expression = objectMapper.treeToValue(condition, QueryExpression.class);
        } catch (Exception exception) {
            throw new AppException("OBJECT_QUERY_GROUP_INVALID", "Condition is not a valid query expression");
        }
        if (expression == null) {
            return null;
        }
        Map<String, String> propertyTypes = new LinkedHashMap<>();
        for (OntologyProperty property : ontologyMapper.findProperties(projectId, objectTypeId)) {
            propertyTypes.put(property.getCode(),
                    property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT));
        }
        int predicates = validateExpression(expression, propertyTypes, 1);
        if (predicates == 0) {
            return "null";
        }
        try {
            return objectMapper.writeValueAsString(expression);
        } catch (Exception exception) {
            throw new AppException("OBJECT_QUERY_GROUP_INVALID", "Condition is not serializable");
        }
    }

    /** 返回谓词数；0 表示整个表达式是空的 GROUP 链（视作恒真）。 */
    private int validateExpression(QueryExpression expression, Map<String, String> propertyTypes, int depth) {
        if (expression == null || depth > MAX_DEPTH) {
            fail("OBJECT_QUERY_DEPTH_EXCEEDED", "Query expression depth exceeds four");
        }
        String kind = upper(expression.kind());
        String operator = upper(expression.operator());
        if ("GROUP".equals(kind)) {
            if (!GROUP_OPERATORS.contains(operator)) {
                fail("OBJECT_QUERY_OPERATOR_INVALID", "Group operator is invalid");
            }
            List<QueryExpression> children = expression.children() == null ? List.of() : expression.children();
            if (children.isEmpty() || children.size() > MAX_CHILDREN || ("NOT".equals(operator) && children.size() != 1)) {
                fail("OBJECT_QUERY_GROUP_INVALID", "Query group children are invalid");
            }
            int predicates = 0;
            for (QueryExpression child : children) {
                predicates += validateExpression(child, propertyTypes, depth + 1);
            }
            return predicates;
        }
        if (!"PREDICATE".equals(kind) || !PREDICATE_OPERATORS.contains(operator)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Predicate operator is invalid");
        }
        if (!propertyTypes.containsKey(expression.property())
                && !"createdAt".equals(expression.property()) && !"updatedAt".equals(expression.property())) {
            fail("OBJECT_QUERY_PROPERTY_INVALID", "Query property is not declared on the object type");
        }
        String type = propertyTypes.get(expression.property());
        JsonNode value = expression.value();
        if (Set.of("GT", "GTE", "LT", "LTE").contains(operator)
                && type != null && !COMPARABLE_TYPES.contains(type)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Comparison is not supported for this property type");
        }
        if ("CONTAINS".equals(operator) && type != null && !CONTAINS_TYPES.contains(type)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Contains is only supported for text or enum properties");
        }
        if ("EXISTS".equals(operator)) {
            return 1;
        }
        if (value == null || value.isNull() || ("IN".equals(operator) && (!value.isArray() || value.isEmpty()))) {
            fail("OBJECT_QUERY_VALUE_INVALID", "Predicate value is invalid");
        }
        return 1;
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static void fail(String code, String message) {
        throw new AppException(code, message);
    }

    private MarkingRuleView toView(MarkingRule rule, Void unused) {
        JsonNode condition = null;
        if (rule.getConditionJson() != null && !"null".equals(rule.getConditionJson())) {
            try {
                condition = objectMapper.readTree(rule.getConditionJson());
            } catch (Exception ignored) {
                condition = null;
            }
        }
        return new MarkingRuleView(
                rule.getId(),
                rule.getName(),
                rule.getObjectTypeId(),
                rule.getMarkingId(),
                condition,
                readableSummary(rule.getProjectId(), rule),
                Boolean.TRUE.equals(rule.getEnabled()),
                rule.getCreatedAt() == null ? null : ISO.format(rule.getCreatedAt()),
                rule.getUpdatedAt() == null ? null : ISO.format(rule.getUpdatedAt())
        );
    }

    String payload(Object... keyValuePairs) {
        Map<String, Object> ordered = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            ordered.put(String.valueOf(keyValuePairs[i]), keyValuePairs[i + 1]);
        }
        try {
            return objectMapper.writeValueAsString(ordered);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
