package com.mgdaas.whartonto.analysis.query;

import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;

import java.util.UUID;

/**
 * 聚合引擎网关:把校验后的聚合语义与过滤条件交给具体存储引擎执行。
 *
 * <p>实现必须遵守结果契约(buckets 结构、{@code (missing)} 桶 key、{@code truncated/truncatedEnd} 语义、
 * {@code skippedValues} 键、{@code objectCount} 为匹配过滤后的对象数),PostgreSQL 内存实现是语义参考实现,
 * 新引擎以逐字段一致的契约测试为准入。
 *
 * <p>WHONTO-38 Task 6:{@code filter} 为行级可见性谓词(行标记集 ⊆ clearance 才可见),
 * {@code null} 表示调用方判定无需过滤(unrestricted / 全集 clearance),引擎直通零开销。
 *
 * <p>引擎能力随实现声明(如候选集规模上限),调用方按能力决定是否放行查询,
 * 而不是依赖全局常量;见 {@link #maxCandidates()}。
 */
public interface ObjectAggregateGateway {
    /**
     * @deprecated WHONTO-38 Task 6 起请使用带行过滤谓词的
     * {@link #aggregate(UUID, UUID, AggregationValidator.ValidatedAggregation, ValidatedObjectQuery, RowVisibilityFilter.Fragment)};
     * 本默认方法保留为无过滤直通(存量契约测试与内部调用方使用)。
     */
    @Deprecated
    default AggregationResult aggregate(UUID projectId, UUID objectTypeId,
                                 AggregationValidator.ValidatedAggregation aggregation, ValidatedObjectQuery where) {
        return aggregate(projectId, objectTypeId, aggregation, where, null);
    }

    AggregationResult aggregate(UUID projectId, UUID objectTypeId,
                                AggregationValidator.ValidatedAggregation aggregation,
                                ValidatedObjectQuery where, RowVisibilityFilter.Fragment filter);

    /**
     * 本引擎单次聚合可扫描的候选对象上限;返回 {@link Integer#MAX_VALUE} 表示不设上限。
     * 内存实现返回 10,000 并在候选集超限时拒绝;SQL 下推实现无候选上限。
     */
    int maxCandidates();
}
