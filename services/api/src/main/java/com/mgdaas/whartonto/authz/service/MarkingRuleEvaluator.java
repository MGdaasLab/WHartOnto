package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.MarkingRule;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.PredicateMatcher;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * WHONTO-38 Task 7：marking 规则重评估（动作写路径）。
 *
 * <p>对一批变更行评估目标类型的全部 enabled 规则（condition_json 为 QueryExpression DSL，
 * 谓词求值复用 {@link PredicateMatcher}），命中即 UPSERT object_marking（source=RULE，
 * marking_rule_id 指向规则）。既有 MANUAL 行不覆盖（SQL 侧 source &lt;&gt; 'MANUAL' 守卫）；
 * 未命中不撤标（spec：禁用/未命中不撤既有标记）。Task 9 回填走
 * {@link #evaluateForObjectsWithCounts}（同一评估逻辑，插入改幂等并附带命中/新增计数）。
 */
@Service
public class MarkingRuleEvaluator {

    private static final Logger log = LoggerFactory.getLogger(MarkingRuleEvaluator.class);

    private final DataPermissionMapper mapper;
    private final ObjectMapper objectMapper;

    public MarkingRuleEvaluator(DataPermissionMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 对变更行评估该类型全部 enabled 规则并 UPSERT object_marking（写路径：动作/hydrate 提交）。
     * 规则条件解析失败时跳过该规则（防御：脏配置不得让动作执行崩溃）。
     */
    public void evaluateForObjects(UUID projectId, UUID objectTypeId, List<ObjectRecord> changedRecords) {
        if (changedRecords == null || changedRecords.isEmpty()) {
            return;
        }
        List<MarkingRule> rules = mapper.findEnabledRulesByType(projectId, objectTypeId);
        if (rules.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (ObjectRecord record : changedRecords) {
            JsonNode properties;
            try {
                properties = objectMapper.readTree(record.getEffectiveProperties() == null
                        ? "{}" : record.getEffectiveProperties());
            } catch (JsonProcessingException exception) {
                log.warn("marking rule evaluation skipped: object {} has invalid properties json",
                        record.getId());
                continue;
            }
            for (MarkingRule rule : rules) {
                QueryExpression condition;
                try {
                    condition = objectMapper.readValue(rule.getConditionJson(), QueryExpression.class);
                } catch (JsonProcessingException exception) {
                    log.warn("marking rule {} skipped: condition_json is not a valid QueryExpression", rule.getId());
                    continue;
                }
                if (PredicateMatcher.matches(condition, properties)) {
                    ObjectMarking marking = new ObjectMarking();
                    marking.setId(UUID.randomUUID());
                    marking.setProjectId(projectId);
                    marking.setObjectRecordId(record.getId());
                    marking.setMarkingId(rule.getMarkingId());
                    marking.setSource("RULE");
                    marking.setMarkingRuleId(rule.getId());
                    marking.setGrantedReason("rule:" + rule.getName());
                    marking.setCreatedAt(now);
                    mapper.upsertRuleObjectMarking(marking);
                }
            }
        }
    }

    /**
     * 带计数的回填变体：评估与写路径相同的全部 enabled 规则，但标记写入用
     * insert-if-absent（回填幂等：既有 MANUAL/RULE 行原样保留，不重写规则归属）。
     * 返回 (matchedRules, appliedMarkings)：
     *
     * <ul>
     *   <li>matchedRules：目标规则条件命中的行数（无论该行此前是否已有标记——回填口径，
     *       供结果摘要/审计展示，避免二次回填永远显示 0）。</li>
     *   <li>appliedMarkings：目标规则实际新插入的打标行数（既有 MANUAL/RULE 行不重复计数）。</li>
     * </ul>
     */
    public BackfillEvaluation evaluateForObjectsWithCounts(
            UUID projectId, UUID objectTypeId, List<ObjectRecord> changedRecords, UUID targetRuleId) {
        long matchedRules = 0;
        long appliedMarkings = 0;
        if (changedRecords == null || changedRecords.isEmpty()) {
            return new BackfillEvaluation(matchedRules, appliedMarkings);
        }
        List<MarkingRule> rules = mapper.findEnabledRulesByType(projectId, objectTypeId);
        if (rules.isEmpty()) {
            return new BackfillEvaluation(matchedRules, appliedMarkings);
        }
        LocalDateTime now = LocalDateTime.now();
        for (ObjectRecord record : changedRecords) {
            JsonNode properties;
            try {
                properties = objectMapper.readTree(record.getEffectiveProperties() == null
                        ? "{}" : record.getEffectiveProperties());
            } catch (JsonProcessingException exception) {
                log.warn("marking rule evaluation skipped: object {} has invalid properties json",
                        record.getId());
                continue;
            }
            for (MarkingRule rule : rules) {
                QueryExpression condition;
                try {
                    condition = objectMapper.readValue(rule.getConditionJson(), QueryExpression.class);
                } catch (JsonProcessingException exception) {
                    log.warn("marking rule {} skipped: condition_json is not a valid QueryExpression", rule.getId());
                    continue;
                }
                if (PredicateMatcher.matches(condition, properties)) {
                    if (rule.getId().equals(targetRuleId)) {
                        matchedRules++;
                    }
                    ObjectMarking marking = new ObjectMarking();
                    marking.setId(UUID.randomUUID());
                    marking.setProjectId(projectId);
                    marking.setObjectRecordId(record.getId());
                    marking.setMarkingId(rule.getMarkingId());
                    marking.setSource("RULE");
                    marking.setMarkingRuleId(rule.getId());
                    marking.setGrantedReason("rule:" + rule.getName());
                    marking.setCreatedAt(now);
                    int inserted = mapper.insertRuleObjectMarkingIfAbsent(marking);
                    if (rule.getId().equals(targetRuleId) && inserted > 0) {
                        appliedMarkings++;
                    }
                }
            }
        }
        return new BackfillEvaluation(matchedRules, appliedMarkings);
    }

    /** 回填评估计数：规则条件命中数与实际新增打标数。 */
    public record BackfillEvaluation(long matchedRules, long appliedMarkings) {
    }
}
