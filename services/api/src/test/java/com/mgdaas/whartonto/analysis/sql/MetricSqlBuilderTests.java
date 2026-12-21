package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MetricSqlBuilderTests {
    private final MetricSqlBuilder builder = new MetricSqlBuilder();

    @Test
    void buildsCountWithoutPropertyBinding() {
        SqlParams params = new SqlParams();

        List<MetricSqlBuilder.MetricSql> metrics = builder.build(
                List.of(new AggregationMetric("COUNT", null, null, null)), params);

        assertThat(metrics).singleElement().satisfies(metric -> {
            assertThat(metric.outputKey()).isEqualTo("COUNT");
            assertThat(metric.valueExpression()).isEqualTo("count(*)");
            assertThat(metric.skipCondition()).isNull();
        });
        assertThat(params.values()).isEmpty();
    }

    @Test
    void buildsSumAndAverageOverNumbersOnly() {
        SqlParams params = new SqlParams();

        List<MetricSqlBuilder.MetricSql> metrics = builder.build(List.of(
                new AggregationMetric("SUM", "amount", null, null),
                new AggregationMetric("AVG", "amount", null, null)), params);

        assertThat(metrics).hasSize(2);
        assertThat(metrics.get(0).outputKey()).isEqualTo("SUM_amount");
        assertThat(metrics.get(0).valueExpression())
                .isEqualTo("coalesce(sum((case when jsonb_typeof(effective_properties -> :metric_property_0)"
                        + " = 'number' then (jsonb_extract_path_text(effective_properties, :metric_property_0))::numeric end)), 0)");
        assertThat(metrics.get(0).skipCondition()).contains("is null");
        assertThat(metrics.get(1).outputKey()).isEqualTo("AVG_amount");
        assertThat(metrics.get(1).valueExpression()).startsWith("round(avg(").endsWith(", 4)");
    }

    @Test
    void buildsConditionalCountWithNumericComparison() {
        SqlParams params = new SqlParams();

        List<MetricSqlBuilder.MetricSql> metrics = builder.build(
                List.of(new AggregationMetric("CONDITIONAL_COUNT", "amount", "GT", 100)), params);

        assertThat(metrics).singleElement().satisfies(metric -> {
            assertThat(metric.outputKey()).isEqualTo("CONDITIONAL_COUNT_amount_GT_100");
            assertThat(metric.valueExpression()).startsWith("count(*) filter (where ");
            assertThat(metric.valueExpression()).contains("> :metric_value_1");
            assertThat(metric.skipCondition()).isNull();
        });
        assertThat(params.values()).containsEntry("metric_value_1", new BigDecimal("100"));
    }
}
