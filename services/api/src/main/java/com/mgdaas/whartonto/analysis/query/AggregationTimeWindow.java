package com.mgdaas.whartonto.analysis.query;

/**
 * 时间窗口候选集过滤(执行器层,不进 Query DSL——DSL 不支持时间窗口语义)。
 * 与前端 {@code QuiverParams.timeWindow} 形状一致:{@code range} 取 7d/30d/90d/qtd,
 * {@code interval} 描述窗口粒度。
 */
public record AggregationTimeWindow(
        String property,
        String interval,
        String range
) {
}
