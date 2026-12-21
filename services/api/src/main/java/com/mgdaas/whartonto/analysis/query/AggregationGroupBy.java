package com.mgdaas.whartonto.analysis.query;

public record AggregationGroupBy(
        String type,
        String property,
        String text,
        String interval
) {
}
