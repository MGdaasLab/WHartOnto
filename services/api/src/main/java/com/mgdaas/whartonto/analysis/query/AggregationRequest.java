package com.mgdaas.whartonto.analysis.query;

import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;

import java.util.List;

public record AggregationRequest(
        java.util.UUID objectTypeId,
        ObjectQueryRequest where,
        List<AggregationMetric> aggregations,
        AggregationGroupBy groupBy,
        Integer maxBuckets,
        AggregationTimeWindow timeWindow
) {
}
