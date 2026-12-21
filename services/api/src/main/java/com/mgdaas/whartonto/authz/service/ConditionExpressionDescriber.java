package com.mgdaas.whartonto.authz.service;

import com.mgdaas.whartonto.runtime.query.QueryExpression;

import java.util.List;
import java.util.Map;

/**
 * WHONTO QjzWAW9q：把打标规则 condition（QueryExpression）渲染成可读表达式，
 * 供规则列表条件列、回填确认弹窗与审计事件 payload 摘要共用。
 *
 * <p>渲染规则（与前端 describeCondition 保持同一语义）：
 * <ul>
 *   <li>PREDICATE：{@code 属性 = 值}；操作符映射 EQ=、NE≠、GT&gt;、GTE≥、LT&lt;、LTE≤、
 *       CONTAINS 包含、IN 属于 (a, b, c)、EXISTS 有值；属性 code 尽量替换为属性显示名。</li>
 *   <li>GROUP(AND/OR)：子式用 且 / 或 连接；与父级连接词不同的子 GROUP 加括号，
 *       例如 {@code 区域 = 华东 且 (金额 ≥ 10000 或 客户等级 = VIP)}。</li>
 *   <li>GROUP(NOT)：{@code 非(子式)}。</li>
 * </ul>
 * 空条件（恒真）返回 null；结构不认识时降级为原始 JSON 字符串。
 */
public final class ConditionExpressionDescriber {

    private static final Map<String, String> OPERATOR_LABELS = Map.ofEntries(
            Map.entry("EQ", "="),
            Map.entry("NE", "≠"),
            Map.entry("GT", ">"),
            Map.entry("GTE", "≥"),
            Map.entry("LT", "<"),
            Map.entry("LTE", "≤"),
            Map.entry("CONTAINS", "包含"),
            Map.entry("IN", "属于"),
            Map.entry("EXISTS", "有值")
    );

    private ConditionExpressionDescriber() {
    }

    /** @return 可读表达式；condition 为 null（恒真）时返回 null */
    public static String describe(QueryExpression condition, Map<String, String> propertyNames) {
        if (condition == null) {
            return null;
        }
        try {
            return render(condition, propertyNames);
        } catch (Exception exception) {
            // 结构不认识（历史数据/手工写入）：降级为原始 JSON，不阻断列表展示
            return null;
        }
    }

    private static String render(QueryExpression expression, Map<String, String> propertyNames) {
        String kind = expression.kind() == null ? "" : expression.kind().trim();
        if ("GROUP".equals(kind)) {
            return renderGroup(expression, propertyNames);
        }
        if ("PREDICATE".equals(kind)) {
            return renderPredicate(expression, propertyNames);
        }
        throw new IllegalArgumentException("Unsupported expression kind: " + expression.kind());
    }

    private static String renderGroup(QueryExpression expression, Map<String, String> propertyNames) {
        String operator = expression.operator() == null ? "" : expression.operator().trim();
        List<QueryExpression> children = expression.children() == null ? List.of() : expression.children();
        if ("NOT".equals(operator)) {
            String joined = children.stream()
                    .map(child -> render(child, propertyNames))
                    .reduce((left, right) -> left + " 且 " + right)
                    .orElse("");
            return "非(" + joined + ")";
        }
        String connector = "OR".equals(operator) ? "或" : "且";
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < children.size(); index++) {
            if (index > 0) {
                text.append(' ').append(connector).append(' ');
            }
            QueryExpression child = children.get(index);
            String rendered = render(child, propertyNames);
            // 与父级连接词不同的子 GROUP 加括号，保证布尔语义可读
            if ("GROUP".equals(child.kind() == null ? "" : child.kind().trim())
                    && child.operator() != null && !child.operator().trim().equals(operator)
                    && !"NOT".equals(child.operator().trim())) {
                text.append('(').append(rendered).append(')');
            } else {
                text.append(rendered);
            }
        }
        return text.toString();
    }

    private static String renderPredicate(QueryExpression expression, Map<String, String> propertyNames) {
        String code = expression.property() == null ? "" : expression.property();
        // 尽量替换为属性显示名；查不到时保留 code（原始 JSON 仍可在 conditionJson 中查）
        String label = propertyNames.getOrDefault(code, code);
        String operatorLabel = OPERATOR_LABELS.getOrDefault(
                expression.operator() == null ? "" : expression.operator().trim(), expression.operator());
        if ("EXISTS".equals(expression.operator())) {
            return label + " " + operatorLabel;
        }
        String value = formatValue(expression.value());
        return label + " " + operatorLabel + " " + value;
    }

    private static String formatValue(com.fasterxml.jackson.databind.JsonNode value) {
        if (value == null || value.isNull()) {
            return "∅";
        }
        if (value.isArray()) {
            StringBuilder text = new StringBuilder("(");
            for (int index = 0; index < value.size(); index++) {
                if (index > 0) {
                    text.append(", ");
                }
                text.append(plainValue(value.get(index)));
            }
            return text.append(')').toString();
        }
        return plainValue(value);
    }

    private static String plainValue(com.fasterxml.jackson.databind.JsonNode value) {
        if (value.isTextual()) {
            return value.asText();
        }
        if (value.isNumber() || value.isBoolean()) {
            return value.asText();
        }
        return value.toString();
    }
}
