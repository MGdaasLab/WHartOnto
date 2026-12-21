package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ObjectQueryValidatorTests {
    private final UUID projectId = UUID.randomUUID();
    private final UUID objectTypeId = UUID.randomUUID();
    private ObjectQueryValidator validator;

    @BeforeEach
    void setUp() {
        OntologyMapper mapper = mock(OntologyMapper.class);
        when(mapper.findObjectType(projectId, objectTypeId)).thenReturn(Optional.of(new OntologyObjectType()));
        when(mapper.findProperties(projectId, objectTypeId)).thenReturn(List.of(
                property("name", "string"), property("amount", "decimal"), property("created", "date"),
                property("active", "boolean"), property("customer_type", "enum")
        ));
        validator = new ObjectQueryValidator(mapper);
    }

    @Test
    void validatesAndNormalizesNestedQuery() {
        QueryExpression where = new QueryExpression("group", "and", null, null, List.of(
                new QueryExpression("predicate", "contains", "name", TextNode.valueOf("Alpha"), null),
                new QueryExpression("group", "not", null, null, List.of(
                        new QueryExpression("predicate", "lt", "amount", IntNode.valueOf(10), null)
                ))
        ));
        ObjectQueryRequest request = new ObjectQueryRequest(
                objectTypeId, " alpha ", where, List.of(new QuerySort("updatedAt", "desc")), 2, 25
        );

        ValidatedObjectQuery result = validator.validate(projectId, request);

        assertThat(result.text()).isEqualTo("alpha");
        assertThat(result.where().operator()).isEqualTo("AND");
        assertThat(result.sort()).containsExactly(new QuerySort("updatedAt", "DESC"));
        assertThat(result.properties()).containsKeys("name", "amount", "created", "active");
    }

    @Test
    void rejectsUnknownPropertyAndIncompatibleOperator() {
        assertCode(predicate("missing", "EQ", TextNode.valueOf("x")), "OBJECT_QUERY_PROPERTY_INVALID");
        assertCode(predicate("amount", "CONTAINS", TextNode.valueOf("x")), "OBJECT_QUERY_OPERATOR_INVALID");
        assertCode(predicate("active", "CONTAINS", TextNode.valueOf("true")), "OBJECT_QUERY_OPERATOR_INVALID");
        assertCode(predicate("customer_type", "GT", TextNode.valueOf("对公")), "OBJECT_QUERY_OPERATOR_INVALID");
    }

    @Test
    void acceptsContainsOperatorForEnumProperties() {
        QueryExpression where = predicate("customer_type", "CONTAINS", TextNode.valueOf("对公"));

        ValidatedObjectQuery result = validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, where, List.of(), 0, 20));

        assertThat(result.where().operator()).isEqualTo("CONTAINS");
        assertThat(result.where().property()).isEqualTo("customer_type");
        assertThat(result.where().value().asText()).isEqualTo("对公");
    }

    @Test
    void acceptsSystemTimestampsAsComparablePredicateProperties() {
        // 对象类型不会声明 updatedAt/createdAt(它们存在 object_record 的列上),
        // 但聚合分桶按它们分组,钻取必须能用同一时间戳做区间谓词。
        QueryExpression where = new QueryExpression("GROUP", "AND", null, null, List.of(
                new QueryExpression("PREDICATE", "GTE", "updatedAt", TextNode.valueOf("2026-09-01"), null),
                new QueryExpression("PREDICATE", "LT", "updatedAt", TextNode.valueOf("2026-09-02"), null),
                new QueryExpression("PREDICATE", "GTE", "createdAt", TextNode.valueOf("2026-01-01T00:00:00"), null)
        ));

        ValidatedObjectQuery result = validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, where, List.of(), 0, 20));

        assertThat(result.where().children()).map(QueryExpression::property)
                .containsExactly("updatedAt", "updatedAt", "createdAt");
    }

    @Test
    void keepsRejectingUndeclaredAndSortOnlyPropertiesAsPredicates() {
        assertCode(predicate("declared_nowhere", "EQ", TextNode.valueOf("x")), "OBJECT_QUERY_PROPERTY_INVALID");
        // primaryKey 只在 normalizeSort 的白名单里,不能顺手变成谓词属性
        assertCode(predicate("primaryKey", "EQ", TextNode.valueOf("C-1")), "OBJECT_QUERY_PROPERTY_INVALID");
        // 系统时间戳以 datetime 注入:文本运算符仍然要被拒,校验没有被放宽
        assertCode(predicate("updatedAt", "CONTAINS", TextNode.valueOf("2026")), "OBJECT_QUERY_OPERATOR_INVALID");
    }

    @Test
    void rejectsInvalidLimits() {
        QueryExpression expression = predicate("name", "EQ", TextNode.valueOf("x"));
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, "x".repeat(501), expression, List.of(), 0, 20)))
                .isInstanceOf(AppException.class).extracting("errorCode").isEqualTo("OBJECT_QUERY_TEXT_TOO_LONG");
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, expression, List.of(), 50, 201)))
                .isInstanceOf(AppException.class).extracting("errorCode").isEqualTo("OBJECT_QUERY_PAGE_INVALID");
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, expression, List.of(), 100, 101)))
                .isInstanceOf(AppException.class).extracting("errorCode").isEqualTo("OBJECT_QUERY_WINDOW_EXCEEDED");
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, expression, List.of(
                        new QuerySort("name", "ASC"), new QuerySort("amount", "ASC"),
                        new QuerySort("created", "ASC"), new QuerySort("primaryKey", "ASC")
                ), 0, 20))).isInstanceOf(AppException.class).extracting("errorCode")
                .isEqualTo("OBJECT_QUERY_SORT_LIMIT");
    }

    @Test
    void rejectsExpressionBeyondDepthFour() {
        QueryExpression expression = predicate("name", "EQ", TextNode.valueOf("x"));
        for (int i = 0; i < 4; i++) {
            expression = new QueryExpression("GROUP", "NOT", null, null, List.of(expression));
        }
        QueryExpression tooDeep = expression;
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, tooDeep, List.of(), 0, 20)))
                .isInstanceOf(AppException.class).extracting("errorCode").isEqualTo("OBJECT_QUERY_DEPTH_EXCEEDED");
    }

    private void assertCode(QueryExpression expression, String code) {
        assertThatThrownBy(() -> validator.validate(projectId,
                new ObjectQueryRequest(objectTypeId, null, expression, List.of(), 0, 20)))
                .isInstanceOf(AppException.class).extracting("errorCode").isEqualTo(code);
    }

    private QueryExpression predicate(String property, String operator, com.fasterxml.jackson.databind.JsonNode value) {
        return new QueryExpression("PREDICATE", operator, property, value, null);
    }

    private OntologyProperty property(String code, String type) {
        OntologyProperty property = new OntologyProperty();
        property.setCode(code);
        property.setDataType(type);
        return property;
    }
}
