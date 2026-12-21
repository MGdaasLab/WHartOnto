package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class ObjectQueryValidator {
    private static final int MAX_DEPTH = 4;
    private static final int MAX_PREDICATES = 50;
    private static final int MAX_CHILDREN = 20;
    private static final int MAX_TEXT = 500;
    private static final int MAX_SORTS = 3;
    private static final int MAX_WINDOW = 10_000;
    private static final Set<String> GROUP_OPERATORS = Set.of("AND", "OR", "NOT");
    private static final Set<String> PREDICATE_OPERATORS = Set.of(
            "EQ", "NE", "GT", "GTE", "LT", "LTE", "CONTAINS", "IN", "EXISTS"
    );
    private static final Set<String> COMPARABLE_TYPES = Set.of(
            "integer", "long", "number", "decimal", "float", "double", "date", "datetime", "timestamp"
    );
    private static final Set<String> CONTAINS_TYPES = Set.of("string", "text", "enum");
    /** 存在 object_record 列上的系统时间戳:对象类型不会声明它们,但排序、分桶与钻取都要按可比字段处理。 */
    private static final Set<String> SYSTEM_TIMESTAMP_PROPERTIES = Set.of("updatedAt", "createdAt");
    private final OntologyMapper ontologyMapper;

    public ObjectQueryValidator(OntologyMapper ontologyMapper) {
        this.ontologyMapper = ontologyMapper;
    }

    public ValidatedObjectQuery validate(UUID projectId, ObjectQueryRequest request) {
        if (request == null || request.objectTypeId() == null) {
            fail("OBJECT_QUERY_TYPE_REQUIRED", "Object type is required");
        }
        ontologyMapper.findObjectType(projectId, request.objectTypeId())
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        Map<String, OntologyProperty> properties = new LinkedHashMap<>();
        for (OntologyProperty property : ontologyMapper.findProperties(projectId, request.objectTypeId())) {
            properties.put(property.getCode(), property);
        }
        SYSTEM_TIMESTAMP_PROPERTIES.forEach(code -> properties.put(code, systemTimestampProperty(code)));

        String text = request.text() == null ? null : request.text().trim();
        if (text != null && text.length() > MAX_TEXT) {
            fail("OBJECT_QUERY_TEXT_TOO_LONG", "Search text exceeds 500 characters");
        }
        if (text != null && text.isEmpty()) {
            text = null;
        }
        int page = request.page() == null ? 0 : request.page();
        int size = request.size() == null ? 50 : request.size();
        if (page < 0 || size < 1 || size > 200) {
            fail("OBJECT_QUERY_PAGE_INVALID", "Page or size is invalid");
        }
        long window = ((long) page + 1L) * size;
        if (window > MAX_WINDOW) {
            fail("OBJECT_QUERY_WINDOW_EXCEEDED", "Result window exceeds 10000 records");
        }

        AtomicInteger predicates = new AtomicInteger();
        QueryExpression where = request.where() == null
                ? null
                : validateExpression(request.where(), properties, 1, predicates);
        List<QuerySort> sorts = request.sort() == null ? List.of() : request.sort();
        if (sorts.size() > MAX_SORTS) {
            fail("OBJECT_QUERY_SORT_LIMIT", "At most three sort fields are allowed");
        }
        List<QuerySort> normalizedSorts = sorts.stream().map(sort -> normalizeSort(sort, properties)).toList();
        return new ValidatedObjectQuery(
                projectId, request.objectTypeId(), text, where, normalizedSorts, page, size, Map.copyOf(properties)
        );
    }

    private QueryExpression validateExpression(
            QueryExpression expression,
            Map<String, OntologyProperty> properties,
            int depth,
            AtomicInteger predicateCount
    ) {
        if (expression == null || depth > MAX_DEPTH) {
            fail("OBJECT_QUERY_DEPTH_EXCEEDED", "Query expression depth exceeds four");
        }
        String kind = upper(expression.kind());
        String operator = upper(expression.operator());
        if ("GROUP".equals(kind)) {
            if (!GROUP_OPERATORS.contains(operator)) {
                fail("OBJECT_QUERY_OPERATOR_INVALID", "Group operator is invalid");
            }
            List<QueryExpression> children = expression.children() == null ? List.of() : expression.children();
            if (children.isEmpty() || children.size() > MAX_CHILDREN || ("NOT".equals(operator) && children.size() != 1)) {
                fail("OBJECT_QUERY_GROUP_INVALID", "Query group children are invalid");
            }
            return new QueryExpression("GROUP", operator, null, null,
                    children.stream().map(child -> validateExpression(child, properties, depth + 1, predicateCount)).toList());
        }
        if (!"PREDICATE".equals(kind) || !PREDICATE_OPERATORS.contains(operator)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Predicate operator is invalid");
        }
        if (predicateCount.incrementAndGet() > MAX_PREDICATES) {
            fail("OBJECT_QUERY_PREDICATE_LIMIT", "Query contains more than 50 predicates");
        }
        OntologyProperty property = properties.get(expression.property());
        if (property == null) {
            fail("OBJECT_QUERY_PROPERTY_INVALID", "Query property is not declared on the object type");
        }
        validateOperator(property, operator, expression.value());
        return new QueryExpression("PREDICATE", operator, property.getCode(), expression.value(), List.of());
    }

    private void validateOperator(OntologyProperty property, String operator, JsonNode value) {
        String type = property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT);
        if (Set.of("GT", "GTE", "LT", "LTE").contains(operator) && !COMPARABLE_TYPES.contains(type)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Comparison is not supported for this property type");
        }
        if ("CONTAINS".equals(operator) && !CONTAINS_TYPES.contains(type)) {
            fail("OBJECT_QUERY_OPERATOR_INVALID", "Contains is only supported for text or enum properties");
        }
        if ("EXISTS".equals(operator)) {
            return;
        }
        if (value == null || value.isNull() || ("IN".equals(operator) && (!value.isArray() || value.isEmpty()))) {
            fail("OBJECT_QUERY_VALUE_INVALID", "Predicate value is invalid");
        }
    }

    /**
     * 系统时间戳的合成属性(datetime):让既有的运算符-类型校验原样生效,
     * 同时不给其他未声明属性开口子。取值由执行器从记录列读取,见 {@link SystemTimestamps}。
     */
    private OntologyProperty systemTimestampProperty(String code) {
        OntologyProperty property = new OntologyProperty();
        property.setCode(code);
        property.setName(code);
        property.setDataType("datetime");
        return property;
    }

    private QuerySort normalizeSort(QuerySort sort, Map<String, OntologyProperty> properties) {
        if (sort == null || sort.field() == null || sort.field().isBlank()) {
            fail("OBJECT_QUERY_SORT_INVALID", "Sort field is required");
        }
        String field = sort.field().trim();
        if (!Set.of("primaryKey", "updatedAt").contains(field) && !properties.containsKey(field)) {
            fail("OBJECT_QUERY_SORT_INVALID", "Sort field is invalid");
        }
        String direction = sort.direction() == null ? "ASC" : upper(sort.direction());
        if (!Set.of("ASC", "DESC").contains(direction)) {
            fail("OBJECT_QUERY_SORT_INVALID", "Sort direction is invalid");
        }
        return new QuerySort(field, direction);
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private void fail(String code, String message) {
        throw new AppException(code, message);
    }
}
