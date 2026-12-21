package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AggregationSqlAssemblerTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("87000000-0000-0000-0000-000000000001");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-21T08:00:00Z"), ZoneOffset.UTC);

    private final AggregationSqlAssembler assembler = new AggregationSqlAssembler(
            new PredicateSqlBuilder(), new GroupKeySqlBuilder(), new MetricSqlBuilder());

    @Test
    void buildsPropertyBucketQueryWithTopOrderingAndTruncationProbe() {
        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("PROPERTY", "status", null, null), 60),
                null, CLOCK);

        assertThat(prepared.bucketsSql())
                .contains("select coalesce(jsonb_extract_path_text(effective_properties, :group_property_0), '(missing)') as bucket_key")
                .contains("count(*) as bucket_rows")
                .contains("from object_record where project_id = cast(:project_id as uuid)")
                .contains("and object_type_id = cast(:object_type_id as uuid)")
                .contains("deleted_at is null")
                .contains("coalesce(jsonb_typeof(effective_properties -> :group_property_0) in ('object', 'array'), false)")
                .contains("group by 1")
                .contains("order by (case when :order_by_count_1 then bucket_rows else 0 end) desc")
                .contains("(bucket_key = '(missing)') asc")
                .contains("bucket_key collate \"C\" asc")
                .contains("limit 61");
        assertThat(prepared.countsSql())
                .contains("count(*) as object_count")
                .contains("count(*) filter (where coalesce(jsonb_typeof(effective_properties -> :group_property_0)"
                        + " in ('object', 'array'), false)) as group_skips");
        assertThat(prepared.parameters())
                .containsEntry("project_id", PROJECT_ID.toString())
                .containsEntry("object_type_id", OBJECT_TYPE_ID.toString())
                .containsEntry("order_by_count_1", true);
        assertThat(prepared.hasCountMetric()).isTrue();
        assertThat(prepared.groupKey().dateBuckets()).isFalse();
    }

    @Test
    void buildsDateBucketQueryOrderedDescendingForLatestTruncation() {
        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID,
                validated(new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY"), 30),
                null, CLOCK);

        assertThat(prepared.bucketsSql())
                .contains("to_char(date_trunc('day', updated_at at time zone :zone_0), 'YYYY-MM-DD') as bucket_key")
                .contains("order by bucket_key desc")
                .contains("limit 31");
        assertThat(prepared.countsSql()).doesNotContain("group_skips");
        assertThat(prepared.groupKey().dateBuckets()).isTrue();
    }

    @Test
    void buildsUngroupedQueryWithoutGroupByOrLimit() {
        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID, validated(null, 60), null, CLOCK);

        assertThat(prepared.bucketsSql())
                .startsWith("select '' as bucket_key, count(*) as v_0")
                .doesNotContain("group by")
                .doesNotContain("limit");
        assertThat(prepared.countsSql()).isEqualTo(
                "select count(*) as object_count from object_record"
                        + " where project_id = cast(:project_id as uuid)"
                        + " and object_type_id = cast(:object_type_id as uuid) and deleted_at is null");
    }

    /** WHONTO-38 Task 6:行可见性谓词注入两条 SQL(分桶 + 计数),clearance 集参数化绑定。 */
    @Test
    void appendsRowVisibilityPredicateToBothQueriesWhenFilterPresent() {
        com.mgdaas.whartonto.authz.service.RowVisibilityFilter.Fragment filter =
                new com.mgdaas.whartonto.authz.service.RowVisibilityFilter.Fragment(
                        List.of(UUID.fromString("00000000-0000-0000-0000-0000000000aa"),
                                UUID.fromString("00000000-0000-0000-0000-0000000000bb")));

        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID, validated(null, 60), null, filter, CLOCK);

        String visibility = "not exists (select 1 from object_marking om"
                + " where om.object_record_id = object_record.id"
                + " and om.marking_id not in (:clearance_0, :clearance_1))";
        assertThat(prepared.bucketsSql()).contains(visibility);
        assertThat(prepared.countsSql()).contains(visibility);
        assertThat(prepared.parameters())
                .containsEntry("clearance_0", UUID.fromString("00000000-0000-0000-0000-0000000000aa"))
                .containsEntry("clearance_1", UUID.fromString("00000000-0000-0000-0000-0000000000bb"));
    }

    /** 零 clearance:任何带标记行都不可见,谓词退化为不带 NOT IN 的存在性检查。 */
    @Test
    void zeroClearanceFilterHidesEveryMarkedRow() {
        com.mgdaas.whartonto.authz.service.RowVisibilityFilter.Fragment filter =
                new com.mgdaas.whartonto.authz.service.RowVisibilityFilter.Fragment(List.of());

        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID, validated(null, 60), null, filter, CLOCK);

        String visibility = "not exists (select 1 from object_marking om"
                + " where om.object_record_id = object_record.id)";
        assertThat(prepared.countsSql()).contains(visibility);
        assertThat(prepared.countsSql()).doesNotContain("not in");
    }

    @Test
    void countsMetricSkipsOnlyForRowsInsideBuckets() {
        AggregationValidator.ValidatedAggregation validated = new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null),
                60, Map.of(), null);

        AggregationSqlAssembler.PreparedAggregation prepared = assembler.assemble(
                PROJECT_ID, OBJECT_TYPE_ID, validated, null, CLOCK);

        assertThat(prepared.countsSql())
                .contains("count(*) filter (where not (coalesce(jsonb_typeof(effective_properties -> :group_property_0)")
                .contains("and (case when jsonb_typeof(effective_properties -> :metric_property_1)"
                        + " = 'number' then (jsonb_extract_path_text(effective_properties, :metric_property_1))::numeric end) is null) as skip_1");
        assertThat(prepared.hasCountMetric()).isTrue();
    }

    private AggregationValidator.ValidatedAggregation validated(AggregationGroupBy groupBy, int maxBuckets) {
        return new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null)),
                groupBy, maxBuckets, Map.of(), null);
    }
}
