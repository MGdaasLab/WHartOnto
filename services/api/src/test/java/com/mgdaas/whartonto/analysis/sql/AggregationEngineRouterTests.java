package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.service.PostgresObjectAggregateGateway;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AggregationEngineRouterTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("87000000-0000-0000-0000-000000000001");

    private final SqlObjectAggregateGateway sql = mock(SqlObjectAggregateGateway.class);
    private final PostgresObjectAggregateGateway memory = mock(PostgresObjectAggregateGateway.class);
    private final AggregationSqlEligibility eligibility = mock(AggregationSqlEligibility.class);
    private final AggregationEngineRouter router = new AggregationEngineRouter(sql, memory, eligibility);

    @Test
    void routesEligibleRequestsToSqlEngine() {
        AggregationValidator.ValidatedAggregation validated = validated();
        AggregationResult expected = new AggregationResult(List.of(), 0L, false, Map.of(), null);
        when(eligibility.isEligible(validated, null)).thenReturn(true);
        when(sql.aggregate(PROJECT_ID, OBJECT_TYPE_ID, validated, null, null)).thenReturn(expected);

        AggregationResult actual = router.aggregate(PROJECT_ID, OBJECT_TYPE_ID, validated, null, null);

        assertThat(actual).isSameAs(expected);
        verify(memory, never()).aggregate(any(), any(), any(), any(), any());
    }

    @Test
    void fallsBackToMemoryEngineWhenIneligible() {
        AggregationValidator.ValidatedAggregation validated = validated();
        when(eligibility.isEligible(validated, null)).thenReturn(false);

        router.aggregate(PROJECT_ID, OBJECT_TYPE_ID, validated, null, null);

        verify(memory).aggregate(PROJECT_ID, OBJECT_TYPE_ID, validated, null, null);
    }

    @Test
    void reportsUnlimitedCandidatesWhenPushdownAvailable() {
        when(eligibility.isPushdownAvailable()).thenReturn(true);
        assertThat(router.maxCandidates()).isEqualTo(Integer.MAX_VALUE);

        when(eligibility.isPushdownAvailable()).thenReturn(false);
        when(memory.maxCandidates()).thenReturn(10_000);
        assertThat(router.maxCandidates()).isEqualTo(10_000);
    }

    private AggregationValidator.ValidatedAggregation validated() {
        return new AggregationValidator.ValidatedAggregation(
                List.of(new AggregationMetric("COUNT", null, null, null)), null, 60, Map.of(), null);
    }
}
