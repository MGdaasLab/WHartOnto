package com.mgdaas.whartonto.analysis.query;

public record AggregationMetric(
        String type,
        String property,
        String operator,
        Object value
) {
}
