package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AggregationSqlEligibilityTests {
    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID OBJECT_TYPE_ID = UUID.randomUUID();

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AggregationPushdownProperties properties = new AggregationPushdownProperties();

    @Test
    void detectsPostgresAndHonoursSwitch() throws Exception {
        AggregationSqlEligibility eligibility = eligibility("PostgreSQL");

        assertThat(eligibility.isPushdownAvailable()).isTrue();
        properties.setPushdownEnabled(false);
        assertThat(eligibility.isPushdownAvailable()).isFalse();
    }

    @Test
    void refusesOnH2() throws Exception {
        assertThat(eligibility("H2").isPushdownAvailable()).isFalse();
    }

    @Test
    void refusesUnparsableSystemTimestampPredicates() throws Exception {
        AggregationSqlEligibility eligibility = eligibility("PostgreSQL");
        QueryExpression where = new QueryExpression("PREDICATE", "GTE", "updatedAt",
                objectMapper.valueToTree("not-a-date"), List.of());

        assertThat(eligibility.isEligible(validated(null), query(where))).isFalse();
    }

    @Test
    void refusesStringValuesForNumericProperties() throws Exception {
        AggregationSqlEligibility eligibility = eligibility("PostgreSQL");
        QueryExpression where = new QueryExpression("PREDICATE", "EQ", "amount",
                objectMapper.valueToTree("100"), List.of());

        assertThat(eligibility.isEligible(validated(null), query(where))).isFalse();
    }

    @Test
    void acceptsSupportedShapes() throws Exception {
        AggregationSqlEligibility eligibility = eligibility("PostgreSQL");
        QueryExpression where = new QueryExpression("PREDICATE", "EQ", "amount",
                objectMapper.valueToTree(100), List.of());

        assertThat(eligibility.isEligible(validated(new AggregationGroupBy("PROPERTY", "status", null, null)),
                query(where))).isTrue();
        assertThat(eligibility.isEligible(validated(new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY")),
                null)).isTrue();
    }

    private AggregationSqlEligibility eligibility(String product) throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn(product);
        return new AggregationSqlEligibility(properties, dataSource);
    }

    private AggregationValidator.ValidatedAggregation validated(AggregationGroupBy groupBy) {
        return new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null)), groupBy, 60, Map.of(), null);
    }

    private ValidatedObjectQuery query(QueryExpression where) {
        OntologyProperty status = property("status", "string");
        OntologyProperty amount = property("amount", "number");
        OntologyProperty updatedAt = property("updatedAt", "datetime");
        return new ValidatedObjectQuery(PROJECT_ID, OBJECT_TYPE_ID, null, where, List.of(), 0, 50,
                Map.of("status", status, "amount", amount, "updatedAt", updatedAt));
    }

    private OntologyProperty property(String code, String dataType) {
        OntologyProperty property = new OntologyProperty();
        property.setCode(code);
        property.setName(code);
        property.setDataType(dataType);
        return property;
    }
}
