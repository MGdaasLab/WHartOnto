package com.mgdaas.whartonto.analysis.sql;

import com.fasterxml.jackson.databind.JsonNode;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.SystemTimestamps;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 把文本检索、Query DSL 谓词树与时间窗口翻译成参数化 PostgreSQL 布尔表达式。
 *
 * <p>语义对齐内存参考实现（见计划 §0）：文本比较一律大小写不敏感；数值比较按属性声明类型
 * 走 numeric；缺失值的 null 语义（LT/LTE/NE 为 true）用显式 {@code is null or} 复刻，
 * 不依赖 SQL 三值逻辑。
 */
@Component
public class PredicateSqlBuilder {
    private static final Set<String> NUMERIC_TYPES = Set.of(
            "integer", "long", "number", "decimal", "float", "double"
    );
    private static final String DATE_PREFIX_PATTERN = "'^[0-9]{4}-[0-9]{2}-[0-9]{2}'";

    public String build(ValidatedObjectQuery where, AggregationTimeWindow timeWindow,
                        SqlParams params, Clock clock) {
        List<String> predicates = new ArrayList<>();
        if (where != null) {
            if (where.text() != null) {
                String text = params.bind("text", where.text().toLowerCase(Locale.ROOT));
                predicates.add("(position(" + text + " in lower(primary_key)) > 0"
                        + " or position(" + text + " in lower(effective_properties::text)) > 0)");
            }
            String filter = expression(where.where(), where.properties(), params);
            if (filter != null) {
                predicates.add(filter);
            }
        }
        if (timeWindow != null) {
            predicates.add(timeWindow(timeWindow, params, clock));
        }
        if (predicates.isEmpty()) {
            return null;
        }
        // 每个谓词/分组自身已带括号;单个谓词直接返回,避免双重包裹。
        return predicates.size() == 1 ? predicates.getFirst()
                : "(" + String.join(" and ", predicates) + ")";
    }

    private String expression(QueryExpression expression, Map<String, OntologyProperty> properties,
                              SqlParams params) {
        if (expression == null) {
            return null;
        }
        if ("GROUP".equals(expression.kind())) {
            List<String> children = new ArrayList<>();
            for (QueryExpression child : expression.children()) {
                String childSql = expression(child, properties, params);
                if (childSql != null) {
                    children.add(childSql);
                }
            }
            if (children.isEmpty()) {
                return null;
            }
            return switch (expression.operator()) {
                case "AND" -> "(" + String.join(" and ", children) + ")";
                case "OR" -> "(" + String.join(" or ", children) + ")";
                case "NOT" -> "(not " + children.getFirst() + ")";
                default -> throw new IllegalStateException(
                        "Unsupported group operator " + expression.operator());
            };
        }
        return predicate(expression, properties, params);
    }

    private String predicate(QueryExpression expression, Map<String, OntologyProperty> properties,
                             SqlParams params) {
        String property = expression.property();
        if (SystemTimestamps.CREATED_AT.equals(property) || SystemTimestamps.UPDATED_AT.equals(property)) {
            return systemTimestampPredicate(property, expression.operator(), expression.value(), params);
        }
        OntologyProperty declared = properties.get(property);
        boolean numeric = declared != null && NUMERIC_TYPES.contains(dataType(declared));
        return propertyPredicate(property, numeric, expression.operator(), expression.value(), params);
    }

    private String propertyPredicate(String property, boolean numeric, String operator,
                                     JsonNode value, SqlParams params) {
        String path = params.bind("property", property);
        String json = "jsonb_extract_path_text(effective_properties, " + path + ")";
        if ("EXISTS".equals(operator)) {
            return "(" + json + " is not null)";
        }
        String text = "lower(" + json + ")";
        String subject = numeric
                ? "(case when jsonb_typeof(effective_properties -> " + path
                        + ") = 'number' then (" + json + ")::numeric end)"
                : text;
        if ("IN".equals(operator)) {
            List<String> binds = new ArrayList<>();
            for (JsonNode element : value) {
                binds.add(params.bind("value", numeric ? numericValue(element) : lowerText(element)));
            }
            return "(" + subject + " is not null and " + subject + " in ("
                    + String.join(", ", binds) + "))";
        }
        if ("CONTAINS".equals(operator)) {
            String needle = params.bind("value", lowerText(value));
            return "(" + json + " is not null and position(" + needle + " in " + text + ") > 0)";
        }
        String bound = params.bind("value", numeric ? numericValue(value) : lowerText(value));
        return switch (operator) {
            case "EQ" -> "(" + subject + " = " + bound + ")";
            case "NE" -> "(" + subject + " is null or " + subject + " <> " + bound + ")";
            case "GT" -> "(" + subject + " is not null and " + subject + " > " + bound + ")";
            case "GTE" -> "(" + subject + " is not null and " + subject + " >= " + bound + ")";
            case "LT" -> "(" + subject + " is null or " + subject + " < " + bound + ")";
            case "LTE" -> "(" + subject + " is null or " + subject + " <= " + bound + ")";
            default -> throw new IllegalStateException("Unsupported predicate operator " + operator);
        };
    }

    private String systemTimestampPredicate(String property, String operator, JsonNode value,
                                            SqlParams params) {
        String column = SystemTimestamps.CREATED_AT.equals(property) ? "created_at" : "updated_at";
        if ("EXISTS".equals(operator)) {
            return "(" + column + " is not null)";
        }
        if ("IN".equals(operator)) {
            List<String> binds = new ArrayList<>();
            for (JsonNode element : value) {
                binds.add(params.bind("timestamp", timestampValue(element)));
            }
            return "(" + column + " in (" + String.join(", ", binds) + "))";
        }
        String bound = params.bind("timestamp", timestampValue(value));
        return switch (operator) {
            case "EQ" -> "(" + column + " = " + bound + ")";
            case "NE" -> "(" + column + " <> " + bound + ")";
            case "GT" -> "(" + column + " > " + bound + ")";
            case "GTE" -> "(" + column + " >= " + bound + ")";
            case "LT" -> "(" + column + " < " + bound + ")";
            case "LTE" -> "(" + column + " <= " + bound + ")";
            default -> throw new IllegalStateException("Unsupported predicate operator " + operator);
        };
    }

    private String timeWindow(AggregationTimeWindow timeWindow, SqlParams params, Clock clock) {
        LocalDateTime start = windowStart(timeWindow, LocalDateTime.now(clock));
        String property = timeWindow.property();
        if (SystemTimestamps.CREATED_AT.equals(property) || SystemTimestamps.UPDATED_AT.equals(property)) {
            String column = SystemTimestamps.CREATED_AT.equals(property) ? "created_at" : "updated_at";
            return "(" + column + " >= " + params.bind("window", Timestamp.valueOf(start)) + ")";
        }
        String path = params.bind("property", property);
        String json = "jsonb_extract_path_text(effective_properties, " + path + ")";
        // pg_input_is_valid 把形状合法但日历非法的日期(如 2026-02-31)判为无效 → NULL → 与内存实现一样排除该记录,而不是让整条查询报错。
        String dayStart = "(case when " + json + " ~ " + DATE_PREFIX_PATTERN
                + " and pg_input_is_valid(left(" + json + ", 10), 'date')"
                + " then left(" + json + ", 10)::date end)::timestamp";
        return "(" + dayStart + " >= " + params.bind("window", Timestamp.valueOf(start)) + ")";
    }

    /** 与内存实现同源的窗口起点：7d/30d/90d 为 now 减 N 天，qtd 为本季度第一天零点。 */
    private LocalDateTime windowStart(AggregationTimeWindow timeWindow, LocalDateTime now) {
        return switch (timeWindow.range().trim()) {
            case "7d" -> now.minusDays(7);
            case "30d" -> now.minusDays(30);
            case "90d" -> now.minusDays(90);
            case "qtd" -> LocalDate.of(now.getYear(), ((now.getMonthValue() - 1) / 3) * 3 + 1, 1)
                    .atStartOfDay();
            default -> now;
        };
    }

    private String dataType(OntologyProperty property) {
        return property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT);
    }

    private String lowerText(JsonNode value) {
        return value.asText().trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal numericValue(JsonNode value) {
        try {
            return new BigDecimal(value.asText().trim());
        } catch (NumberFormatException exception) {
            throw new IllegalStateException(
                    "Numeric predicate value is not a number: " + value.asText(), exception);
        }
    }

    private Timestamp timestampValue(JsonNode value) {
        return Timestamp.valueOf(SystemTimestampValues.parse(value)
                .orElseThrow(() -> new IllegalStateException(
                        "System timestamp predicate must be eligible before building SQL")));
    }
}
