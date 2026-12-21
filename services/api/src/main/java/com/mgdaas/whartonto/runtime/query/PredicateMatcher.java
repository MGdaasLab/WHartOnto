package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * WHONTO-38 Task 7：QueryExpression 谓词求值的共享出口。
 *
 * <p>从 {@link PostgresObjectQueryExecutor} 抽出的纯内存匹配逻辑，供对象查询与
 * marking 规则评估（{@code MarkingRuleEvaluator}）两处复用，语义保持一致：
 * GROUP 递归、PREDICATE 按操作符比较（数字/布尔/文本忽略大小写）。
 *
 * <p>{@code record} 感知重载保留系统时间戳取值行为（createdAt/updatedAt 读记录列，
 * 与聚合分桶同源同格式，见 {@link SystemTimestamps}）；{@code record} 为 null 的重载
 * 纯按 properties JSON 取值，供只有属性快照的调用方使用（系统时间戳视为缺失）。
 */
public final class PredicateMatcher {

    private PredicateMatcher() {
    }

    /** 纯 properties 匹配（marking 规则评估路径）。 */
    public static boolean matches(QueryExpression expression, JsonNode properties) {
        return matches(expression, properties, null);
    }

    /** record 感知匹配（对象查询路径，行为与原 executor 私有实现一致）。 */
    public static boolean matches(QueryExpression expression, JsonNode properties, ObjectRecord record) {
        if (expression == null) {
            return true;
        }
        if ("GROUP".equals(expression.kind())) {
            return switch (expression.operator()) {
                case "AND" -> expression.children().stream().allMatch(child -> matches(child, properties, record));
                case "OR" -> expression.children().stream().anyMatch(child -> matches(child, properties, record));
                case "NOT" -> !matches(expression.children().getFirst(), properties, record);
                default -> false;
            };
        }
        JsonNode actual = predicateValue(expression.property(), properties, record);
        return switch (expression.operator()) {
            case "EXISTS" -> actual != null && !actual.isNull();
            case "EQ" -> compare(actual, expression.value()) == 0;
            case "NE" -> compare(actual, expression.value()) != 0;
            case "GT" -> compare(actual, expression.value()) > 0;
            case "GTE" -> compare(actual, expression.value()) >= 0;
            case "LT" -> compare(actual, expression.value()) < 0;
            case "LTE" -> compare(actual, expression.value()) <= 0;
            case "CONTAINS" -> actual != null && actual.isTextual()
                    && actual.asText().toLowerCase(Locale.ROOT)
                    .contains(expression.value().asText().toLowerCase(Locale.ROOT));
            case "IN" -> actual != null
                    && iterable(expression.value()).stream().anyMatch(value -> compare(actual, value) == 0);
            default -> false;
        };
    }

    /**
     * 谓词取值:系统时间戳读记录列(与聚合分桶同源同格式,见 {@link SystemTimestamps}),
     * 其余属性仍按原样读 properties JSON。声明属性即使与系统时间戳同名也以列为准,
     * 否则桶的成员和钻取结果会来自两个不同的来源。record 为 null 时系统时间戳视为缺失。
     */
    static JsonNode predicateValue(String property, JsonNode properties, ObjectRecord record) {
        if (SystemTimestamps.UPDATED_AT.equals(property) || SystemTimestamps.CREATED_AT.equals(property)) {
            if (record == null) {
                return JsonNodeFactory.instance.nullNode();
            }
            return SystemTimestamps.key(property, record)
                    .<JsonNode>map(TextNode::valueOf)
                    .orElseGet(JsonNodeFactory.instance::nullNode);
        }
        return properties.get(property);
    }

    static List<JsonNode> iterable(JsonNode array) {
        List<JsonNode> values = new ArrayList<>();
        array.forEach(values::add);
        return values;
    }

    public static int compare(JsonNode left, JsonNode right) {
        if (left == null || left.isNull()) {
            return right == null || right.isNull() ? 0 : -1;
        }
        if (right == null || right.isNull()) {
            return 1;
        }
        if (left.isNumber() && right.isNumber()) {
            return new BigDecimal(left.asText()).compareTo(new BigDecimal(right.asText()));
        }
        if (left.isBoolean() && right.isBoolean()) {
            return Boolean.compare(left.asBoolean(), right.asBoolean());
        }
        return left.asText().compareToIgnoreCase(right.asText());
    }
}
