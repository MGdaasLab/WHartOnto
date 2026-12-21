package com.mgdaas.whartonto.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.query.ObjectAggregateGateway;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.PostgresObjectQueryExecutor;
import com.mgdaas.whartonto.runtime.query.SystemTimestamps;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * PostgreSQL 内存聚合引擎:全量候选拉取 → 内存过滤 → 分桶,是结果契约的语义参考实现。
 * 候选集规模以 {@link PostgresObjectQueryExecutor#MAX_CANDIDATES} 为上限。
 */
@Component
public class PostgresObjectAggregateGateway implements ObjectAggregateGateway {
    private static final DateTimeFormatter ISO_LOCAL_DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final String MISSING_KEY = "(missing)";
    private final PostgresObjectQueryExecutor executor;
    private final RuntimeMapper runtimeMapper;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PostgresObjectAggregateGateway(PostgresObjectQueryExecutor executor, RuntimeMapper runtimeMapper,
                                          ObjectMapper objectMapper, Clock clock) {
        this.executor = executor;
        this.runtimeMapper = runtimeMapper;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public int maxCandidates() {
        return PostgresObjectQueryExecutor.MAX_CANDIDATES;
    }

    @Override
    public AggregationResult aggregate(UUID projectId, UUID objectTypeId,
                                       AggregationValidator.ValidatedAggregation validated,
                                       ValidatedObjectQuery where,
                                       RowVisibilityFilter.Fragment filter) {
        LocalDateTime windowStart = validated.timeWindow() == null
                ? null
                : windowStart(validated.timeWindow(), LocalDateTime.now(clock));

        // WHONTO-38 Task 6: 候选查询注入行可见性谓词(4 参重载),不可见行不进任何统计
        List<ObjectRecord> candidates = runtimeMapper.findObjectCandidates(
                projectId, objectTypeId, PostgresObjectQueryExecutor.MAX_CANDIDATES + 1, filter
        );
        if (candidates.size() > PostgresObjectQueryExecutor.MAX_CANDIDATES) {
            throw new AppException("OBJECT_QUERY_TOO_BROAD", "Query exceeds the PostgreSQL fallback candidate limit");
        }

        List<MatchedRecord> matched = new ArrayList<>();
        for (ObjectRecord record : candidates) {
            JsonNode properties = parse(record.getEffectiveProperties());
            if (where != null && !executor.matchesRecord(where, record)) {
                continue;
            }
            MatchedRecord entry = new MatchedRecord(record, properties);
            if (windowStart != null && !withinTimeWindow(entry, validated.timeWindow(), windowStart)) {
                continue;
            }
            matched.add(entry);
        }

        AggregationGroupBy groupBy = validated.groupBy();
        Map<String, Long> skipped = new LinkedHashMap<>();
        Buckets buckets;
        if (groupBy == null) {
            buckets = new Buckets(List.of(aggregateBucket("", matched, validated.metrics(), skipped)), false, null);
        } else if ("DATE_BUCKET".equals(upper(groupBy.type()))) {
            buckets = dateBuckets(matched, groupBy, validated, skipped);
        } else {
            buckets = propertyBuckets(matched, groupBy, validated, skipped);
        }
        return new AggregationResult(
                buckets.items(), matched.size(), buckets.truncated(), skipped, buckets.truncatedEnd());
    }

    private Buckets dateBuckets(
            List<MatchedRecord> matched, AggregationGroupBy groupBy,
            AggregationValidator.ValidatedAggregation validated, Map<String, Long> skipped
    ) {
        String property = groupBy.property();
        Map<String, List<MatchedRecord>> grouped = new LinkedHashMap<>();
        long groupSkips = 0;
        for (MatchedRecord entry : matched) {
            String key = systemTimestampKey(property, entry.record())
                    .or(() -> propertyDateKey(entry.properties().get(property)))
                    .orElse(null);
            if (key == null) {
                groupSkips++;
                continue;
            }
            String bucketKey = truncateInterval(key, groupBy.interval());
            if (bucketKey == null) {
                groupSkips++;
                continue;
            }
            grouped.computeIfAbsent(bucketKey, ignored -> new ArrayList<>()).add(entry);
        }
        if (groupSkips > 0) {
            skipped.put("GROUP_BY", groupSkips);
        }
        List<AggregationResult.AggregationBucket> buckets = grouped.entrySet().stream()
                .map(entry -> aggregateBucket(entry.getKey(), entry.getValue(), validated.metrics(), skipped))
                .sorted(Comparator.comparing(AggregationResult.AggregationBucket::key))
                .toList();
        return truncateBuckets(buckets, validated.maxBuckets(), AggregationResult.TruncatedEnd.LATEST);
    }

    private Optional<String> systemTimestampKey(String property, ObjectRecord record) {
        return SystemTimestamps.key(property, record);
    }

    /**
     * 时间窗口起点:7d/30d/90d 为 now 减 N 天,qtd 为本季度第一天零点,与前端 {@code timeRangeStartDate} 语义一致。
     */
    private LocalDateTime windowStart(AggregationTimeWindow timeWindow, LocalDateTime now) {
        return switch (timeWindow.range().trim()) {
            case "7d" -> now.minusDays(7);
            case "30d" -> now.minusDays(30);
            case "90d" -> now.minusDays(90);
            case "qtd" -> LocalDate.of(now.getYear(), ((now.getMonthValue() - 1) / 3) * 3 + 1, 1).atStartOfDay();
            default -> now;
        };
    }

    /**
     * 候选集时间窗口过滤:属性为系统时间戳时读记录列,否则读声明的 date/datetime 属性,
     * 复用 dateBuckets 的时间戳解析(缺时间戳或无法解析的对象无法证明在窗口内,按 {@code >= NULL} 语义排除)。
     */
    private boolean withinTimeWindow(MatchedRecord entry, AggregationTimeWindow timeWindow, LocalDateTime start) {
        return windowTimestamp(timeWindow.property(), entry)
                .map(timestamp -> !timestamp.isBefore(start))
                .orElse(false);
    }

    private Optional<LocalDateTime> windowTimestamp(String property, MatchedRecord entry) {
        return systemTimestampKey(property, entry.record())
                .or(() -> propertyDateKey(entry.properties().get(property)))
                .flatMap(PostgresObjectAggregateGateway::parseLocalDateTime);
    }

    private static Optional<LocalDateTime> parseLocalDateTime(String key) {
        try {
            return Optional.of(LocalDateTime.parse(key));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    private Optional<String> propertyDateKey(JsonNode value) {
        if (value == null || !value.isTextual()) {
            return Optional.empty();
        }
        String text = value.asText().trim();
        LocalDate date;
        try {
            if (text.length() >= 10) {
                date = LocalDate.parse(text.substring(0, 10));
            } else {
                date = LocalDate.parse(text);
            }
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
        return Optional.of(date.format(ISO_LOCAL_DATE) + "T00:00");
    }

    private String truncateInterval(String key, String interval) {
        LocalDate date;
        try {
            date = LocalDate.parse(key.substring(0, 10));
        } catch (RuntimeException exception) {
            return null;
        }
        return switch (upper(interval)) {
            case "DAY" -> date.format(ISO_LOCAL_DATE);
            case "WEEK" -> {
                LocalDate start = date.with(DayOfWeek.MONDAY);
                yield start.format(ISO_LOCAL_DATE);
            }
            case "MONTH" -> date.withDayOfMonth(1).format(ISO_LOCAL_DATE);
            default -> null;
        };
    }

    private Buckets propertyBuckets(
            List<MatchedRecord> matched, AggregationGroupBy groupBy,
            AggregationValidator.ValidatedAggregation validated, Map<String, Long> skipped
    ) {
        Map<String, List<MatchedRecord>> grouped = new LinkedHashMap<>();
        long groupSkips = 0;
        for (MatchedRecord entry : matched) {
            JsonNode value = entry.properties().get(groupBy.property());
            String key;
            if (value == null || value.isNull()) {
                key = MISSING_KEY;
            } else if (value.isBoolean()) {
                key = Boolean.toString(value.asBoolean());
            } else if (value.isObject() || value.isArray()) {
                groupSkips++;
                continue;
            } else {
                key = value.asText();
            }
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry);
        }
        if (groupSkips > 0) {
            skipped.put("GROUP_BY", groupSkips);
        }
        List<AggregationResult.AggregationBucket> buckets = new ArrayList<>(grouped.entrySet().stream()
                .map(entry -> aggregateBucket(entry.getKey(), entry.getValue(), validated.metrics(), skipped))
                .toList());
        buckets.sort(Comparator.<AggregationResult.AggregationBucket, Long>
                        comparing(bucket -> ((Number) bucket.values().getOrDefault("COUNT", 0L)).longValue()).reversed()
                .thenComparing(AggregationResult.AggregationBucket::key, PostgresObjectAggregateGateway::compareBucketKeys));
        return truncateBuckets(List.copyOf(buckets), validated.maxBuckets(), AggregationResult.TruncatedEnd.TOP);
    }

    /**
     * Orders bucket keys ascending, but keeps the synthetic "(missing)" key after concrete keys.
     * Plain lexicographic order would place "(missing)" before every uppercase key because
     * '(' sorts ahead of letters; the dashboard contract expects concrete keys first on ties.
     */
    private static int compareBucketKeys(String left, String right) {
        boolean leftMissing = MISSING_KEY.equals(left);
        boolean rightMissing = MISSING_KEY.equals(right);
        if (leftMissing != rightMissing) {
            return leftMissing ? 1 : -1;
        }
        return left.compareTo(right);
    }

    /**
     * 桶数超过上限时截断,并如实上报 {@code truncated} 与保留端,让看板能提示“只展示了哪一端、多少个桶”。
     *
     * <p>保留端随桶的排序语义而定,不能一律取前缀:
     * 时间桶按时间升序返回,前缀是最旧的桶,取前缀会让 90d+DAY(90 个桶 > 60)悄悄丢掉最近一个月,
     * 因此保留后缀({@link AggregationResult.TruncatedEnd#LATEST});属性分组已按计数降序排列,
     * 前缀就是计数最高的分组({@link AggregationResult.TruncatedEnd#TOP})。
     */
    private Buckets truncateBuckets(
            List<AggregationResult.AggregationBucket> buckets, int maxBuckets,
            AggregationResult.TruncatedEnd keptEnd
    ) {
        if (buckets.size() <= maxBuckets) {
            return new Buckets(List.copyOf(buckets), false, null);
        }
        int from = keptEnd == AggregationResult.TruncatedEnd.LATEST ? buckets.size() - maxBuckets : 0;
        return new Buckets(List.copyOf(buckets.subList(from, from + maxBuckets)), true, keptEnd);
    }

    private AggregationResult.AggregationBucket aggregateBucket(
            String key, List<MatchedRecord> rows, List<AggregationMetric> metrics, Map<String, Long> skipped
    ) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (AggregationMetric metric : metrics) {
            String type = upper(metric.type());
            if ("COUNT".equals(type)) {
                values.put("COUNT", (long) rows.size());
                continue;
            }
            String outputKey = outputKey(metric);
            if ("CONDITIONAL_COUNT".equals(type)) {
                String operator = upper(metric.operator());
                values.put(outputKey, rows.stream()
                        .filter(row -> compare(row.properties().get(metric.property()), operator, metric.value()))
                        .count());
                continue;
            }
            List<BigDecimal> numbers = new ArrayList<>();
            long skip = 0;
            for (MatchedRecord row : rows) {
                JsonNode value = row.properties().get(metric.property());
                if (value == null || !value.isNumber()) {
                    skip++;
                    continue;
                }
                numbers.add(value.decimalValue());
            }
            if (skip > 0) {
                skipped.merge(outputKey, skip, Long::sum);
            }
            if ("SUM".equals(type)) {
                values.put(outputKey, numbers.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
            } else {
                values.put(outputKey, numbers.isEmpty() ? null
                        : numbers.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(BigDecimal.valueOf(numbers.size()), 4, RoundingMode.HALF_UP));
            }
        }
        return new AggregationResult.AggregationBucket(key, values);
    }

    private boolean compare(JsonNode actual, String operator, Object expected) {
        if (actual == null || !actual.isNumber() || expected == null) {
            return false;
        }
        BigDecimal left = actual.decimalValue();
        BigDecimal right = toBigDecimal(expected);
        int comparison = left.compareTo(right);
        return switch (operator) {
            case "EQ" -> comparison == 0;
            case "NE" -> comparison != 0;
            case "GT" -> comparison > 0;
            case "GTE" -> comparison >= 0;
            case "LT" -> comparison < 0;
            case "LTE" -> comparison <= 0;
            default -> false;
        };
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        return new BigDecimal(String.valueOf(value));
    }

    private String outputKey(AggregationMetric metric) {
        String type = upper(metric.type());
        if ("CONDITIONAL_COUNT".equals(type)) {
            return type + "_" + metric.property() + "_" + upper(metric.operator()) + "_" + String.valueOf(metric.value());
        }
        return type + "_" + metric.property();
    }

    private JsonNode parse(String value) {
        try {
            return objectMapper.readTree(value == null ? "{}" : value);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored object properties are invalid", exception);
        }
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private record MatchedRecord(ObjectRecord record, JsonNode properties) {
    }

    /** 分桶结果:截断标记与保留端随桶一起返回,避免调用方拿到桶却不知道被裁掉了哪一端。 */
    private record Buckets(
            List<AggregationResult.AggregationBucket> items,
            boolean truncated,
            AggregationResult.TruncatedEnd truncatedEnd
    ) {
    }
}
