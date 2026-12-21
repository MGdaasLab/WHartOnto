package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GroupKeySqlBuilderTests {
    private final GroupKeySqlBuilder builder = new GroupKeySqlBuilder();

    @Test
    void buildsMissingAwarePropertyKeyAndSkipCondition() {
        SqlParams params = new SqlParams();

        GroupKeySqlBuilder.GroupKeySql sql = builder.build(validated(
                new AggregationGroupBy("PROPERTY", "status", null, null)), params);

        assertThat(sql.selectExpression())
                .isEqualTo("coalesce(jsonb_extract_path_text(effective_properties, :group_property_0), '(missing)')");
        assertThat(sql.skipExpression())
                .isEqualTo("coalesce(jsonb_typeof(effective_properties -> :group_property_0) in ('object', 'array'), false)");
        assertThat(sql.dateBuckets()).isFalse();
    }

    @Test
    void buildsDayWeekMonthBucketsFromSystemTimestamps() {
        for (String interval : List.of("DAY", "WEEK", "MONTH")) {
            SqlParams params = new SqlParams();
            GroupKeySqlBuilder.GroupKeySql sql = builder.build(validated(
                    new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, interval)), params);

            String unit = interval.toLowerCase();
            assertThat(sql.selectExpression())
                    .isEqualTo("to_char(date_trunc('" + unit
                            + "', updated_at at time zone :zone_0), 'YYYY-MM-DD')");
            assertThat(sql.skipExpression()).isNull();
            assertThat(sql.dateBuckets()).isTrue();
            assertThat(params.values()).containsEntry("zone_0", java.time.ZoneId.systemDefault().getId());
        }
    }

    @Test
    void buildsBucketsFromDeclaredDatePropertiesWithSkipGuard() {
        SqlParams params = new SqlParams();

        GroupKeySqlBuilder.GroupKeySql sql = builder.build(validated(
                new AggregationGroupBy("DATE_BUCKET", "paid_at", null, "MONTH")), params);

        assertThat(sql.selectExpression()).contains("left(jsonb_extract_path_text(effective_properties, :group_property_0), 10)::date")
                .startsWith("to_char(date_trunc('month'")
                .endsWith(", 'YYYY-MM-DD')");
        assertThat(sql.skipExpression())
                .contains("is distinct from 'string'")
                .contains("coalesce(");
        assertThat(sql.skipExpression())
                .contains("pg_input_is_valid(left(jsonb_extract_path_text(effective_properties, :group_property_0), 10), 'date')");
        assertThat(sql.selectExpression())
                .contains("pg_input_is_valid(left(jsonb_extract_path_text(effective_properties, :group_property_0), 10), 'date')");
    }

    @Test
    void usesConstantKeyWhenGroupingIsAbsent() {
        GroupKeySqlBuilder.GroupKeySql sql = builder.build(validated(null), new SqlParams());

        assertThat(sql.selectExpression()).isEqualTo("''");
        assertThat(sql.skipExpression()).isNull();
        assertThat(sql.dateBuckets()).isFalse();
    }

    private AggregationValidator.ValidatedAggregation validated(AggregationGroupBy groupBy) {
        return new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null)),
                groupBy, 60, Map.of(), null);
    }
}
