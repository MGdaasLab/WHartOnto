package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SqlObjectAggregateGatewayTests {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID OBJECT_TYPE_ID = UUID.randomUUID();

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final SqlObjectAggregateGateway gateway = new SqlObjectAggregateGateway(
            jdbcTemplate, new AggregationSqlAssembler(
            new PredicateSqlBuilder(), new GroupKeySqlBuilder(), new MetricSqlBuilder()),
            Clock.systemUTC());

    @Test
    void mapsPropertyBucketsCountsAndSkippedValues() throws SQLException {
        stubCounts(7L, 2L, Map.of(1, 3L));
        stubBuckets(new String[]{"ACTIVE", "CLOSED", "(missing)"},
                new Object[][]{{3L, new BigDecimal("350")}, {2L, null}, {2L, new BigDecimal("10")}});

        AggregationResult result = gateway.aggregate(PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("PROPERTY", "status", null, null), 60), null);

        assertThat(result.objectCount()).isEqualTo(7L);
        assertThat(result.truncated()).isFalse();
        assertThat(result.truncatedEnd()).isNull();
        assertThat(result.skippedValues()).containsEntry("GROUP_BY", 2L).containsEntry("SUM_amount", 3L);
        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key)
                .containsExactly("ACTIVE", "CLOSED", "(missing)");
        assertThat(result.buckets().get(0).values())
                .containsEntry("COUNT", 3L).containsEntry("SUM_amount", new BigDecimal("350"));
        assertThat(result.buckets().get(1).values()).containsEntry("SUM_amount", null);
    }

    @Test
    void marksPropertyBucketsTruncatedAtTop() throws SQLException {
        stubCounts(5L, 0L, Map.of());
        stubBuckets(new String[]{"A", "B"}, new Object[][]{{3L}, {2L}});

        AggregationResult result = gateway.aggregate(PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("PROPERTY", "status", null, null), 1), null);

        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key).containsExactly("A");
        assertThat(result.truncated()).isTrue();
        assertThat(result.truncatedEnd()).isEqualTo(AggregationResult.TruncatedEnd.TOP);
    }

    @Test
    void marksDateBucketsTruncatedAtLatestAndKeepsAscendingOrder() throws SQLException {
        stubCounts(4L, null, Map.of());
        // 日期桶按倒序查询:最新在前
        stubBuckets(new String[]{"2026-10-03", "2026-10-02"}, new Object[][]{{2L}, {2L}});

        AggregationResult result = gateway.aggregate(PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY"), 1), null);

        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key)
                .containsExactly("2026-10-03");
        assertThat(result.truncated()).isTrue();
        assertThat(result.truncatedEnd()).isEqualTo(AggregationResult.TruncatedEnd.LATEST);
    }

    @Test
    void returnsDateBucketsAscendingEvenWhenNotTruncated() throws SQLException {
        stubCounts(4L, null, Map.of());
        // buckets 查询按 key 倒序返回(最新在前);3 桶 < maxBuckets 60,不触发截断分支
        stubBuckets(new String[]{"2026-10-03", "2026-10-02", "2026-10-01"},
                new Object[][]{{2L, new BigDecimal("30")}, {1L, new BigDecimal("10")}, {1L, new BigDecimal("10")}});

        AggregationResult result = gateway.aggregate(PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY"), 60), null);

        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key)
                .containsExactly("2026-10-01", "2026-10-02", "2026-10-03");
        assertThat(result.truncated()).isFalse();
        assertThat(result.truncatedEnd()).isNull();
    }

    @Test
    void returnsRawAverageFromDatabase() throws SQLException {
        stubCounts(2L, null, Map.of());
        stubBuckets(new String[]{"2026-10-03"}, new Object[][]{{new BigDecimal("116.6667")}});

        AggregationResult result = gateway.aggregate(PROJECT_ID, OBJECT_TYPE_ID,
                new AggregationValidator.ValidatedAggregation(
                        List.of(new AggregationMetric("AVG", "amount", null, null)),
                        new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY"), 60, Map.of(), null),
                null);

        assertThat(result.buckets().getFirst().values()).containsEntry("AVG_amount", new BigDecimal("116.6667"));
    }

    // ---- stubbing / fixtures ----

    @SuppressWarnings("unchecked")
    private void stubCounts(Long objectCount, Long groupSkips, Map<Integer, Long> metricSkips) {
        when(jdbcTemplate.queryForObject(anyString(), anyMap(), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    ResultSet rs = countsRowSet(objectCount, groupSkips, metricSkips);
                    return mapper.mapRow(rs, 0);
                });
    }

    @SuppressWarnings("unchecked")
    private void stubBuckets(String[] keys, Object[][] metricValues) {
        when(jdbcTemplate.query(anyString(), anyMap(), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    List<Object> rows = new java.util.ArrayList<>();
                    for (int row = 0; row < keys.length; row++) {
                        rows.add(mapper.mapRow(bucketRowSet(keys[row], metricValues[row]), row));
                    }
                    return rows;
                });
    }

    private ResultSet countsRowSet(Long objectCount, Long groupSkips, Map<Integer, Long> metricSkips) throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong(anyString())).thenAnswer(invocation -> {
            String label = invocation.getArgument(0);
            if ("object_count".equals(label)) {
                return objectCount;
            }
            if ("group_skips".equals(label)) {
                return groupSkips == null ? 0L : groupSkips;
            }
            if (label.startsWith("skip_")) {
                return metricSkips.getOrDefault(Integer.parseInt(label.substring(5)), 0L);
            }
            throw new IllegalArgumentException("Unexpected count column " + label);
        });
        return rs;
    }

    private ResultSet bucketRowSet(String key, Object[] values) throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("bucket_key")).thenReturn(key);
        for (int index = 0; index < values.length; index++) {
            when(rs.getObject("v_" + index)).thenReturn(values[index]);
        }
        return rs;
    }

    private AggregationValidator.ValidatedAggregation validated(AggregationGroupBy groupBy, int maxBuckets) {
        return new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                groupBy, maxBuckets, Map.of(), null);
    }
}
