package com.mgdaas.whartonto.analysis.sql;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PredicateSqlBuilderTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("87000000-0000-0000-0000-000000000001");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-21T08:00:00Z"), ZoneOffset.UTC);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PredicateSqlBuilder builder = new PredicateSqlBuilder();

    @Test
    void buildsCaseInsensitiveEqualityForTextProperties() {
        SqlParams params = new SqlParams();

        String sql = builder.build(query(predicate("EQ", "status", "ACTIVE")), null, params, CLOCK);

        assertThat(sql).isEqualTo(
                "(lower(jsonb_extract_path_text(effective_properties, :property_0)) = :value_1)");
        assertThat(params.values()).containsEntry("property_0", "status").containsEntry("value_1", "active");
    }

    @Test
    void keepsNullSatisfiesForLessThanAndNotEquals() {
        SqlParams params = new SqlParams();

        String sql = builder.build(query(predicate("LT", "amount", 100)), null, params, CLOCK);

        assertThat(sql).contains("is null or").contains("< :value_1");
        assertThat(params.values()).containsEntry("value_1", new BigDecimal("100"));
    }

    @Test
    void buildsNumericEqualityGuardedByJsonType() {
        SqlParams params = new SqlParams();

        String sql = builder.build(query(predicate("GTE", "amount", 10)), null, params, CLOCK);

        assertThat(sql).contains("jsonb_typeof(effective_properties -> :property_0) = 'number'")
                .contains(">= :value_1");
    }

    @Test
    void buildsContainsCaseInsensitively() {
        SqlParams params = new SqlParams();

        String sql = builder.build(query(predicate("CONTAINS", "status", "Act")), null, params, CLOCK);

        assertThat(sql).contains("position(:value_1 in lower(jsonb_extract_path_text")
                .contains("is not null");
        assertThat(params.values()).containsEntry("value_1", "act");
    }

    @Test
    void buildsInAndExists() {
        SqlParams params = new SqlParams();

        QueryExpression in = expression("PREDICATE", "IN", "status", objectMapper.valueToTree(List.of("A", "b")));
        QueryExpression exists = expression("PREDICATE", "EXISTS", "status", null);
        String sql = builder.build(query(in), null, params, CLOCK);
        assertThat(sql).isEqualTo("(lower(jsonb_extract_path_text(effective_properties, :property_0)) is not null"
                + " and lower(jsonb_extract_path_text(effective_properties, :property_0)) in (:value_1, :value_2))");
        assertThat(params.values()).containsEntry("value_1", "a").containsEntry("value_2", "b");

        SqlParams existsParams = new SqlParams();
        assertThat(builder.build(query(exists), null, existsParams, CLOCK))
                .isEqualTo("(jsonb_extract_path_text(effective_properties, :property_0) is not null)");
    }

    @Test
    void buildsNestedBooleanGroups() {
        SqlParams params = new SqlParams();
        QueryExpression where = expression("GROUP", "AND", null, null, List.of(
                expression("GROUP", "OR", null, null, List.of(
                        predicate("EQ", "status", "ACTIVE"),
                        predicate("EQ", "status", "CLOSED"))),
                expression("GROUP", "NOT", null, null, List.of(predicate("EQ", "level", "VIP")))));

        String sql = builder.build(query(where), null, params, CLOCK);

        assertThat(sql).startsWith("(((lower(")
                .contains(" or ")
                .contains(") and (not (lower(");
    }

    @Test
    void buildsTextSearchAcrossPrimaryKeyAndProperties() {
        SqlParams params = new SqlParams();

        ValidatedObjectQuery query = new ValidatedObjectQuery(
                PROJECT_ID, OBJECT_TYPE_ID, "Order", null, List.of(), 0, 50, Map.of());
        String sql = builder.build(query, null, params, CLOCK);

        assertThat(sql).contains("position(:text_0 in lower(primary_key)) > 0")
                .contains("position(:text_0 in lower(effective_properties::text)) > 0");
        assertThat(params.values()).containsEntry("text_0", "order");
    }

    @Test
    void convertsSystemTimestampPredicatesToTimestamps() {
        SqlParams params = new SqlParams();

        String sql = builder.build(query(predicate("GTE", "updatedAt", "2026-09-01")), null, params, CLOCK);

        assertThat(sql).isEqualTo("(updated_at >= :timestamp_0)");
        assertThat(params.values()).containsEntry("timestamp_0",
                java.sql.Timestamp.valueOf(LocalDateTime.of(2026, 9, 1, 0, 0)));
    }

    @Test
    void buildsTimeWindowsForSystemAndDeclaredDateProperties() {
        SqlParams systemParams = new SqlParams();
        String system = builder.build(null,
                new AggregationTimeWindow("updatedAt", "DAY", "30d"), systemParams, CLOCK);
        assertThat(system).isEqualTo("(updated_at >= :window_0)");
        assertThat(systemParams.values()).containsEntry("window_0",
                java.sql.Timestamp.valueOf(LocalDateTime.of(2026, 9, 21, 8, 0)));

        SqlParams dateParams = new SqlParams();
        String declared = builder.build(null,
                new AggregationTimeWindow("paid_at", "DAY", "7d"), dateParams, CLOCK);
        assertThat(declared).contains("jsonb_extract_path_text(effective_properties, :property_0)")
                .contains("then left(")
                .contains("::date end)::timestamp >= :window_1");
    }

    @Test
    void guardsDeclaredDateWindowAgainstCalendarInvalidStoredValues() {
        SqlParams params = new SqlParams();

        String sql = builder.build(null, new AggregationTimeWindow("paid_at", "DAY", "7d"), params, CLOCK);

        assertThat(sql).contains(
                "pg_input_is_valid(left(jsonb_extract_path_text(effective_properties, :property_0), 10), 'date')");
        assertThat(sql).contains(
                "then left(jsonb_extract_path_text(effective_properties, :property_0), 10)::date end)::timestamp");
    }

    @Test
    void returnsNullWhenNothingToFilter() {
        assertThat(builder.build(null, null, new SqlParams(), CLOCK)).isNull();
        assertThat(builder.build(query(null), null, new SqlParams(), CLOCK)).isNull();
    }

    // ---- fixtures ----

    private ValidatedObjectQuery query(QueryExpression where) {
        OntologyProperty status = property("status", "string");
        OntologyProperty amount = property("amount", "number");
        OntologyProperty level = property("level", "string");
        OntologyProperty updatedAt = property("updatedAt", "datetime");
        OntologyProperty paidAt = property("paid_at", "date");
        return new ValidatedObjectQuery(PROJECT_ID, OBJECT_TYPE_ID, null, where, List.of(), 0, 50,
                Map.of("status", status, "amount", amount, "level", level,
                        "updatedAt", updatedAt, "paid_at", paidAt));
    }

    private QueryExpression predicate(String operator, String property, Object value) {
        JsonNode node = value == null ? null : objectMapper.valueToTree(value);
        return expression("PREDICATE", operator, property, node);
    }

    private QueryExpression expression(String kind, String operator, String property, JsonNode value) {
        return expression(kind, operator, property, value, List.of());
    }

    private QueryExpression expression(String kind, String operator, String property, JsonNode value,
                                       List<QueryExpression> children) {
        return new QueryExpression(kind, operator, property, value, children);
    }

    private OntologyProperty property(String code, String dataType) {
        OntologyProperty property = new OntologyProperty();
        property.setCode(code);
        property.setName(code);
        property.setDataType(dataType);
        return property;
    }
}
