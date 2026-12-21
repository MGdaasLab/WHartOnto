package com.mgdaas.whartonto.analysis.query;

import java.util.List;
import java.util.Map;

/**
 * 聚合结果。
 *
 * <p>{@code truncated} 只说明“桶被裁过”,看板还需要知道裁掉的是哪一端才能给出准确提示,
 * 因此 {@code truncatedEnd} 如实上报保留下来的那一端(未截断时为 {@code null})。
 */
public record AggregationResult(
        List<AggregationBucket> buckets,
        long objectCount,
        boolean truncated,
        Map<String, Long> skippedValues,
        TruncatedEnd truncatedEnd
) {
    /** 被保留的桶来自序列的哪一端。 */
    public enum TruncatedEnd {
        /**
         * 时间桶:按时间升序返回,保留最近 {@code maxBuckets} 个桶,丢弃最旧的一端。
         * 近期数据才是分析对象,提示应写成“仅展示最近 N 个数据点”。
         */
        LATEST,
        /**
         * 属性分组:按计数降序返回,保留计数最高的 {@code maxBuckets} 个分组,丢弃尾部的小分组。
         * 提示应写成“仅展示前 N 个分组”。
         */
        TOP
    }

    public record AggregationBucket(String key, Map<String, Object> values) {
    }
}
