package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 生成每个指标的聚合表达式、跳过计数条件与输出键。
 *
 * <p>SUM/AVG 只用 JSON number 参与（与内存实现一致），非数值/缺失通过 {@code skipCondition}
 * 在计数查询里累计进 {@code skippedValues}；CONDITIONAL_COUNT 不产生跳过计数。
 * 输出键与内存实现 {@code outputKey(metric)} 完全一致，前端与 drill-down 依赖它。
 */
@Component
public class MetricSqlBuilder {
    public record MetricSql(String outputKey, String valueExpression, String skipCondition) {
    }

    public List<MetricSql> build(List<AggregationMetric> metrics, SqlParams params) {
        List<MetricSql> result = new ArrayList<>();
        for (AggregationMetric metric : metrics) {
            String type = upper(metric.type());
            if ("COUNT".equals(type)) {
                result.add(new MetricSql("COUNT", "count(*)", null));
                continue;
            }
            String path = params.bind("metric_property", metric.property());
            String json = "jsonb_extract_path_text(effective_properties, " + path + ")";
            String number = "(case when jsonb_typeof(effective_properties -> " + path
                    + ") = 'number' then (" + json + ")::numeric end)";
            if ("SUM".equals(type)) {
                result.add(new MetricSql(type + "_" + metric.property(),
                        "coalesce(sum(" + number + "), 0)", number + " is null"));
                continue;
            }
            if ("AVG".equals(type)) {
                result.add(new MetricSql(type + "_" + metric.property(),
                        "round(avg(" + number + "), 4)", number + " is null"));
                continue;
            }
            String operator = upper(metric.operator());
            String value = params.bind("metric_value", new BigDecimal(String.valueOf(metric.value())));
            String outputKey = type + "_" + metric.property() + "_" + operator + "_" + metric.value();
            result.add(new MetricSql(outputKey,
                    "count(*) filter (where " + number + " " + comparison(operator) + " " + value + ")",
                    null));
        }
        return result;
    }

    private String comparison(String operator) {
        return switch (operator) {
            case "EQ" -> "=";
            case "NE" -> "<>";
            case "GT" -> ">";
            case "GTE" -> ">=";
            case "LT" -> "<";
            case "LTE" -> "<=";
            default -> throw new IllegalStateException("Unsupported conditional operator " + operator);
        };
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
