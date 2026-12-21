package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.runtime.query.SystemTimestamps;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.Locale;

/**
 * 生成分组键 SQL 与 GROUP_BY 跳过条件。
 *
 * <p>跳过条件返回「该行是否应被排除出桶」的正向布尔表达式（永远不会是 NULL）：
 * 属性分组只跳过 JSON object/array 值；日期桶跳过非文本、缺失与不可解析的值。
 * 被跳过的行仍计入 {@code objectCount}，并汇总进 {@code skippedValues.GROUP_BY}。
 */
@Component
public class GroupKeySqlBuilder {
    private static final String DATE_PREFIX_PATTERN = "'^[0-9]{4}-[0-9]{2}-[0-9]{2}'";

    public record GroupKeySql(String selectExpression, String skipExpression, boolean dateBuckets) {
    }

    public GroupKeySql build(AggregationValidator.ValidatedAggregation validated, SqlParams params) {
        AggregationGroupBy groupBy = validated.groupBy();
        if (groupBy == null) {
            return new GroupKeySql("''", null, false);
        }
        if ("PROPERTY".equals(upper(groupBy.type()))) {
            String path = params.bind("group_property", groupBy.property());
            String json = "jsonb_extract_path_text(effective_properties, " + path + ")";
            String skip = "coalesce(jsonb_typeof(effective_properties -> " + path
                    + ") in ('object', 'array'), false)";
            return new GroupKeySql("coalesce(" + json + ", '(missing)')", skip, false);
        }
        return dateBucket(groupBy, params);
    }

    private GroupKeySql dateBucket(AggregationGroupBy groupBy, SqlParams params) {
        String property = groupBy.property();
        String unit = switch (upper(groupBy.interval())) {
            case "DAY" -> "day";
            case "WEEK" -> "week";
            case "MONTH" -> "month";
            default -> throw new IllegalStateException("Unsupported bucket interval " + groupBy.interval());
        };
        String source;
        String skip;
        if (SystemTimestamps.CREATED_AT.equals(property) || SystemTimestamps.UPDATED_AT.equals(property)) {
            String column = SystemTimestamps.CREATED_AT.equals(property) ? "created_at" : "updated_at";
            source = column + " at time zone " + params.bind("zone", ZoneId.systemDefault().getId());
            skip = null;
        } else {
            String path = params.bind("group_property", property);
            String json = "jsonb_extract_path_text(effective_properties, " + path + ")";
            source = "(case when " + json + " ~ " + DATE_PREFIX_PATTERN
                    + " and pg_input_is_valid(left(" + json + ", 10), 'date')"
                    + " then left(" + json + ", 10)::date end)::timestamp";
            skip = "(jsonb_typeof(effective_properties -> " + path + ") is distinct from 'string')"
                    + " or coalesce(not (" + json + " ~ " + DATE_PREFIX_PATTERN
                    + " and pg_input_is_valid(left(" + json + ", 10), 'date')), true)";
        }
        return new GroupKeySql(
                "to_char(date_trunc('" + unit + "', " + source + "), 'YYYY-MM-DD')", skip, true);
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
