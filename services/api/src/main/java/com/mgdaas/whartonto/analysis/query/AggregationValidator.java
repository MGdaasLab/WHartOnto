package com.mgdaas.whartonto.analysis.query;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class AggregationValidator {
    public static final int DEFAULT_MAX_BUCKETS = 60;
    public static final int MAX_BUCKETS = 200;
    private static final Set<String> METRIC_TYPES = Set.of("COUNT", "SUM", "AVG", "CONDITIONAL_COUNT");
    private static final Set<String> COMPARISON_OPERATORS = Set.of("EQ", "NE", "GT", "GTE", "LT", "LTE");
    private static final Set<String> NUMERIC_TYPES = Set.of(
            "integer", "long", "number", "decimal", "float", "double"
    );
    private static final Set<String> DATE_TYPES = Set.of("date", "datetime", "timestamp");
    private static final Set<String> BUCKET_INTERVALS = Set.of("DAY", "WEEK", "MONTH");
    private static final Set<String> TIME_WINDOW_RANGES = Set.of("7d", "30d", "90d", "qtd");

    private final OntologyMapper ontologyMapper;

    public AggregationValidator(OntologyMapper ontologyMapper) {
        this.ontologyMapper = ontologyMapper;
    }

    public ValidatedAggregation validate(UUID projectId, AggregationRequest request) {
        if (request == null || request.objectTypeId() == null) {
            throw new AppException("OBJECT_QUERY_TYPE_REQUIRED", "Object type is required");
        }
        ontologyMapper.findObjectType(projectId, request.objectTypeId())
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        Map<String, OntologyProperty> properties = new LinkedHashMap<>();
        for (OntologyProperty property : ontologyMapper.findProperties(projectId, request.objectTypeId())) {
            properties.put(property.getCode(), property);
        }

        List<AggregationMetric> metrics = request.aggregations() == null ? List.of() : request.aggregations();
        if (metrics.isEmpty() || metrics.size() > 10) {
            throw new AppException("ANALYSIS_AGGREGATION_INVALID", "Between one and ten aggregations are required");
        }
        for (AggregationMetric metric : metrics) {
            String type = upper(metric.type());
            if (!METRIC_TYPES.contains(type)) {
                throw new AppException("ANALYSIS_AGGREGATION_INVALID", "Unknown aggregation type: " + type);
            }
            if (type.equals("COUNT")) {
                continue;
            }
            OntologyProperty property = properties.get(metric.property());
            if (property == null || !NUMERIC_TYPES.contains(dataType(property))) {
                throw new AppException("ANALYSIS_METRIC_PROPERTY_INVALID",
                        "Aggregation property must be a declared numeric property: " + metric.property());
            }
            if (type.equals("CONDITIONAL_COUNT")) {
                String operator = upper(metric.operator());
                if (!COMPARISON_OPERATORS.contains(operator) || metric.value() == null) {
                    throw new AppException("ANALYSIS_AGGREGATION_INVALID",
                            "CONDITIONAL_COUNT requires a comparison operator and value");
                }
            }
        }

        AggregationGroupBy groupBy = request.groupBy();
        if (groupBy != null) {
            String type = upper(groupBy.type());
            if ("PROPERTY".equals(type)) {
                OntologyProperty property = properties.get(groupBy.property());
                if (property == null
                        || !Set.of("string", "text", "enum", "boolean").contains(dataType(property))) {
                    throw new AppException("ANALYSIS_GROUP_PROPERTY_INVALID",
                            "Group-by property must be a declared string, enum, or boolean property");
                }
            } else if ("DATE_BUCKET".equals(type)) {
                String property = groupBy.property();
                boolean systemTimestamp = "updatedAt".equals(property) || "createdAt".equals(property);
                OntologyProperty declared = properties.get(property);
                if (!systemTimestamp && (declared == null || !DATE_TYPES.contains(dataType(declared)))) {
                    throw new AppException("ANALYSIS_DATE_PROPERTY_INVALID",
                            "Date bucket property must be updatedAt, createdAt, or a declared date/datetime property");
                }
                String interval = upper(groupBy.interval());
                if (!BUCKET_INTERVALS.contains(interval)) {
                    throw new AppException("ANALYSIS_DATE_PROPERTY_INVALID",
                            "Date bucket interval must be DAY, WEEK, or MONTH");
                }
            } else {
                throw new AppException("ANALYSIS_GROUP_PROPERTY_INVALID", "Unknown group-by type: " + type);
            }
        }

        int maxBuckets = request.maxBuckets() == null ? DEFAULT_MAX_BUCKETS : request.maxBuckets();
        if (maxBuckets < 1 || maxBuckets > MAX_BUCKETS) {
            throw new AppException("ANALYSIS_TOO_MANY_BUCKETS", "Bucket limit must be between 1 and 200");
        }
        validateTimeWindow(request.timeWindow(), properties);
        return new ValidatedAggregation(metrics, groupBy, maxBuckets, properties, request.timeWindow());
    }

    /** 时间窗口由执行器在拉取候选集时附加,因此只校验形状与属性可比较性。 */
    private void validateTimeWindow(AggregationTimeWindow timeWindow, Map<String, OntologyProperty> properties) {
        if (timeWindow == null) {
            return;
        }
        if (timeWindow.range() == null || !TIME_WINDOW_RANGES.contains(timeWindow.range().trim())) {
            throw new AppException("ANALYSIS_TIME_WINDOW_INVALID", "Time window range must be 7d, 30d, 90d, or qtd");
        }
        if (!BUCKET_INTERVALS.contains(upper(timeWindow.interval()))) {
            throw new AppException("ANALYSIS_TIME_WINDOW_INVALID", "Time window interval must be DAY, WEEK, or MONTH");
        }
        String property = timeWindow.property();
        boolean systemTimestamp = "updatedAt".equals(property) || "createdAt".equals(property);
        OntologyProperty declared = properties.get(property);
        if (!systemTimestamp && (declared == null || !DATE_TYPES.contains(dataType(declared)))) {
            throw new AppException("ANALYSIS_TIME_WINDOW_INVALID",
                    "Time window property must be updatedAt, createdAt, or a declared date/datetime property");
        }
    }

    public record ValidatedAggregation(
            List<AggregationMetric> metrics,
            AggregationGroupBy groupBy,
            int maxBuckets,
            Map<String, OntologyProperty> properties,
            AggregationTimeWindow timeWindow
    ) {
    }

    private String dataType(OntologyProperty property) {
        return property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT);
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
