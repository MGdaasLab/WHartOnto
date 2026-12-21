package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.query.ObjectAggregateGateway;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * PostgreSQL SQL 实现：执行下推查询并把结果映射回与内存实现逐字段一致的 {@link AggregationResult}。
 *
 * <p>截断语义：分桶 SQL 多取一个桶（{@code maxBuckets + 1}）探测是否被裁。PROPERTY 桶已按
 * 计数降序返回，丢弃第 N+1 个即 TOP；DATE_BUCKET 按 key 倒序查询，取前 N 个后反转为升序，
 * 即 LATEST。
 */
@Component
public class SqlObjectAggregateGateway implements ObjectAggregateGateway {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final AggregationSqlAssembler assembler;
    private final Clock clock;

    @Autowired
    public SqlObjectAggregateGateway(DataSource dataSource, AggregationPushdownProperties properties,
                                     AggregationSqlAssembler assembler, Clock clock) {
        this(aggregationJdbcTemplate(dataSource, properties), assembler, clock);
    }

    SqlObjectAggregateGateway(NamedParameterJdbcTemplate jdbcTemplate,
                              AggregationSqlAssembler assembler, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.assembler = assembler;
        this.clock = clock;
    }

    @Override
    public AggregationResult aggregate(UUID projectId, UUID objectTypeId,
                                       AggregationValidator.ValidatedAggregation validated,
                                       ValidatedObjectQuery where,
                                       RowVisibilityFilter.Fragment filter) {
        AggregationSqlAssembler.PreparedAggregation prepared =
                assembler.assemble(projectId, objectTypeId, validated, where, filter, clock);
        Map<String, Object> parameters = prepared.parameters();
        Counts counts = jdbcTemplate.queryForObject(prepared.countsSql(), parameters,
                (resultSet, rowNum) -> counts(prepared, resultSet));
        List<BucketRow> rows = jdbcTemplate.query(prepared.bucketsSql(), parameters,
                (resultSet, rowNum) -> bucket(prepared, resultSet));
        return toResult(validated, prepared, counts, rows);
    }

    @Override
    public int maxCandidates() {
        return Integer.MAX_VALUE;
    }

    private AggregationResult toResult(AggregationValidator.ValidatedAggregation validated,
                                       AggregationSqlAssembler.PreparedAggregation prepared,
                                       Counts counts, List<BucketRow> rows) {
        boolean truncated = false;
        AggregationResult.TruncatedEnd truncatedEnd = null;
        List<BucketRow> selected = rows;
        if (validated.groupBy() != null && rows.size() > prepared.maxBuckets()) {
            truncated = true;
            selected = new ArrayList<>(rows.subList(0, prepared.maxBuckets()));
            if (prepared.groupKey().dateBuckets()) {
                truncatedEnd = AggregationResult.TruncatedEnd.LATEST;
            } else {
                truncatedEnd = AggregationResult.TruncatedEnd.TOP;
            }
        }
        // 日期桶的 buckets 查询统一按 key 倒序取(limit maxBuckets+1 探测最新一端),
        // 返回契约要求时间升序,因此无论是否截断都要反转;PROPERTY 桶本就按 TOP 序返回,不动。
        if (validated.groupBy() != null && prepared.groupKey().dateBuckets()) {
            selected = new ArrayList<>(selected);
            Collections.reverse(selected);
        }
        List<AggregationResult.AggregationBucket> buckets = new ArrayList<>(selected.size());
        for (BucketRow row : selected) {
            Map<String, Object> values = new LinkedHashMap<>();
            for (int index = 0; index < prepared.metricSql().size(); index++) {
                values.put(prepared.metricSql().get(index).outputKey(), row.values().get(index));
            }
            buckets.add(new AggregationResult.AggregationBucket(row.key(), values));
        }
        Map<String, Long> skipped = new LinkedHashMap<>();
        if (counts.groupSkips() > 0) {
            skipped.put("GROUP_BY", counts.groupSkips());
        }
        counts.metricSkips().forEach((index, value) -> {
            if (value > 0) {
                skipped.put(prepared.metricSql().get(index).outputKey(), value);
            }
        });
        return new AggregationResult(buckets, counts.objectCount(), truncated, skipped, truncatedEnd);
    }

    private Counts counts(AggregationSqlAssembler.PreparedAggregation prepared, ResultSet resultSet)
            throws SQLException {
        long objectCount = resultSet.getLong("object_count");
        long groupSkips = prepared.groupKey().skipExpression() == null ? 0L : resultSet.getLong("group_skips");
        Map<Integer, Long> metricSkips = new LinkedHashMap<>();
        for (int index = 0; index < prepared.metricSql().size(); index++) {
            if (prepared.metricSql().get(index).skipCondition() != null) {
                metricSkips.put(index, resultSet.getLong("skip_" + index));
            }
        }
        return new Counts(objectCount, groupSkips, metricSkips);
    }

    private BucketRow bucket(AggregationSqlAssembler.PreparedAggregation prepared, ResultSet resultSet)
            throws SQLException {
        List<Object> values = new ArrayList<>(prepared.metricSql().size());
        for (int index = 0; index < prepared.metricSql().size(); index++) {
            values.add(metricValue(prepared.metricSql().get(index), resultSet.getObject("v_" + index)));
        }
        return new BucketRow(resultSet.getString("bucket_key"), values);
    }

    private Object metricValue(MetricSqlBuilder.MetricSql metric, Object raw) {
        if (raw == null) {
            return null;
        }
        if (metric.outputKey().startsWith("COUNT") || metric.outputKey().startsWith("CONDITIONAL_COUNT")) {
            return ((Number) raw).longValue();
        }
        return raw instanceof BigDecimal decimal ? decimal : new BigDecimal(raw.toString());
    }

    private static NamedParameterJdbcTemplate aggregationJdbcTemplate(
            DataSource dataSource, AggregationPushdownProperties properties) {
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setQueryTimeout(properties.getQueryTimeoutSeconds());
        return new NamedParameterJdbcTemplate(template);
    }

    private record Counts(long objectCount, long groupSkips, Map<Integer, Long> metricSkips) {
    }

    private record BucketRow(String key, List<Object> values) {
    }
}
