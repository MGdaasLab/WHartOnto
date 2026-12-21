package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 把校验后的聚合请求组装成两条 SQL：
 *
 * <ul>
 *   <li>分桶查询：内层按分组键聚合出 {@code bucket_key / bucket_rows / v_0..v_n}，外层做排序与
 *       {@code maxBuckets + 1} 探测；</li>
 *   <li>计数查询：一次扫描同时给出 {@code objectCount}、GROUP_BY 跳过数、以及 SUM/AVG 的跳过数
 *       （只统计进入桶的行，与内存实现一致）。</li>
 * </ul>
 */
@Component
public class AggregationSqlAssembler {
    private final PredicateSqlBuilder predicates;
    private final GroupKeySqlBuilder groupKeys;
    private final MetricSqlBuilder metrics;

    public record PreparedAggregation(
            String bucketsSql,
            String countsSql,
            Map<String, Object> parameters,
            GroupKeySqlBuilder.GroupKeySql groupKey,
            List<MetricSqlBuilder.MetricSql> metricSql,
            int maxBuckets,
            boolean hasCountMetric
    ) {
    }

    public AggregationSqlAssembler(PredicateSqlBuilder predicates, GroupKeySqlBuilder groupKeys,
                                   MetricSqlBuilder metrics) {
        this.predicates = predicates;
        this.groupKeys = groupKeys;
        this.metrics = metrics;
    }

    public PreparedAggregation assemble(UUID projectId, UUID objectTypeId,
                                        AggregationValidator.ValidatedAggregation validated,
                                        ValidatedObjectQuery where, Clock clock) {
        return assemble(projectId, objectTypeId, validated, where, null, clock);
    }

    /**
     * WHONTO-38 Task 6:{@code filter} 为行级可见性谓词(行标记集 ⊆ clearance 才可见),
     * {@code null} 直通。语义与 RuntimeMapper 的 rowVisibilityFilter 片段一致:
     * 存在任何未获 clearance 的标记 ⇒ 行不可见。
     */
    public PreparedAggregation assemble(UUID projectId, UUID objectTypeId,
                                        AggregationValidator.ValidatedAggregation validated,
                                        ValidatedObjectQuery where, RowVisibilityFilter.Fragment filter, Clock clock) {
        SqlParams params = new SqlParams();
        String predicate = predicates.build(where, validated.timeWindow(), params, clock);
        GroupKeySqlBuilder.GroupKeySql groupKey = groupKeys.build(validated, params);
        List<MetricSqlBuilder.MetricSql> metricSql = metrics.build(validated.metrics(), params);
        boolean hasCount = validated.metrics().stream()
                .anyMatch(metric -> "COUNT".equals(upper(metric.type())));

        String base = "from object_record where project_id = " + uuidParam(params, "project_id", projectId)
                + " and object_type_id = " + uuidParam(params, "object_type_id", objectTypeId)
                + " and deleted_at is null"
                + (predicate == null ? "" : " and " + predicate)
                + (filter == null ? "" : " and " + rowVisibility(filter, params));
        String columns = metricColumns(metricSql);
        String bucketsSql = validated.groupBy() == null
                ? "select '' as bucket_key" + (columns.isEmpty() ? "" : ", " + columns) + " " + base
                : groupedBuckets(base, groupKey, columns, metricSql.size(), validated.maxBuckets(),
                        params, hasCount);
        return new PreparedAggregation(bucketsSql, counts(base, groupKey, metricSql), params.values(),
                groupKey, metricSql, validated.maxBuckets(), hasCount);
    }

    private String groupedBuckets(String base, GroupKeySqlBuilder.GroupKeySql groupKey, String columns,
                                  int metricCount, int maxBuckets, SqlParams params, boolean hasCount) {
        String inner = "select " + groupKey.selectExpression() + " as bucket_key, count(*) as bucket_rows"
                + (columns.isEmpty() ? "" : ", " + columns)
                + " " + base
                + (groupKey.skipExpression() == null ? "" : " and not (" + groupKey.skipExpression() + ")")
                + " group by 1";
        String order = groupKey.dateBuckets()
                ? "order by bucket_key desc"
                : "order by (case when " + params.bind("order_by_count", hasCount)
                        + " then bucket_rows else 0 end) desc,"
                        + " (bucket_key = '(missing)') asc, bucket_key collate \"C\" asc";
        return "select bucket_key" + aliases(metricCount) + " from (" + inner + ") b " + order
                + " limit " + (maxBuckets + 1);
    }

    private String aliases(int metricCount) {
        if (metricCount == 0) {
            return "";
        }
        List<String> aliases = new ArrayList<>();
        for (int index = 0; index < metricCount; index++) {
            aliases.add("v_" + index);
        }
        return ", " + String.join(", ", aliases);
    }

    private String metricColumns(List<MetricSqlBuilder.MetricSql> metrics) {
        List<String> columns = new ArrayList<>();
        for (int index = 0; index < metrics.size(); index++) {
            columns.add(metrics.get(index).valueExpression() + " as v_" + index);
        }
        return String.join(", ", columns);
    }

    private String counts(String base, GroupKeySqlBuilder.GroupKeySql groupKey,
                          List<MetricSqlBuilder.MetricSql> metrics) {
        StringBuilder sql = new StringBuilder("select count(*) as object_count");
        String skip = groupKey.skipExpression();
        if (skip != null) {
            sql.append(", count(*) filter (where ").append(skip).append(") as group_skips");
        }
        for (int index = 0; index < metrics.size(); index++) {
            String metricSkip = metrics.get(index).skipCondition();
            if (metricSkip == null) {
                continue;
            }
            sql.append(", count(*) filter (where ");
            if (skip != null) {
                sql.append("not (").append(skip).append(") and ");
            }
            sql.append(metricSkip).append(") as skip_").append(index);
        }
        return sql.append(' ').append(base).toString();
    }

    private String uuidParam(SqlParams params, String prefix, UUID value) {
        return "cast(" + params.fixed(prefix, value.toString()) + " as uuid)";
    }

    /**
     * 行可见性谓词,与 RuntimeMapper 的 rowVisibilityFilter 片段同语义:
     * clearanceIds 空列表 = 零 clearance,任何带标记行都不可见。
     */
    private String rowVisibility(RowVisibilityFilter.Fragment filter, SqlParams params) {
        if (filter.clearanceIds() == null || filter.clearanceIds().isEmpty()) {
            return "not exists (select 1 from object_marking om where om.object_record_id = object_record.id)";
        }
        List<String> ids = new ArrayList<>(filter.clearanceIds().size());
        for (UUID id : filter.clearanceIds()) {
            ids.add(params.bind("clearance", id));
        }
        return "not exists (select 1 from object_marking om where om.object_record_id = object_record.id"
                + " and om.marking_id not in (" + String.join(", ", ids) + "))";
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
