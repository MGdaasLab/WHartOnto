package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.query.ObjectAggregateGateway;
import com.mgdaas.whartonto.analysis.service.PostgresObjectAggregateGateway;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 聚合引擎路由：满足 {@link AggregationSqlEligibility} 时走 PostgreSQL SQL 下推，
 * 否则回落内存参考实现（H2、非 PostgreSQL、开关关闭、个别无法精确下推的谓词）。
 */
@Component
@Primary
public class AggregationEngineRouter implements ObjectAggregateGateway {
    private static final Logger LOGGER = LoggerFactory.getLogger(AggregationEngineRouter.class);

    private final SqlObjectAggregateGateway sqlGateway;
    private final PostgresObjectAggregateGateway memoryGateway;
    private final AggregationSqlEligibility eligibility;

    public AggregationEngineRouter(SqlObjectAggregateGateway sqlGateway,
                                   PostgresObjectAggregateGateway memoryGateway,
                                   AggregationSqlEligibility eligibility) {
        this.sqlGateway = sqlGateway;
        this.memoryGateway = memoryGateway;
        this.eligibility = eligibility;
    }

    @Override
    public AggregationResult aggregate(UUID projectId, UUID objectTypeId,
                                       AggregationValidator.ValidatedAggregation validated,
                                       ValidatedObjectQuery where,
                                       RowVisibilityFilter.Fragment filter) {
        if (eligibility.isEligible(validated, where)) {
            LOGGER.debug("Aggregation engine=postgres-pushdown project={} objectType={}",
                    projectId, objectTypeId);
            return sqlGateway.aggregate(projectId, objectTypeId, validated, where, filter);
        }
        LOGGER.debug("Aggregation engine=postgres-memory project={} objectType={}",
                projectId, objectTypeId);
        return memoryGateway.aggregate(projectId, objectTypeId, validated, where, filter);
    }

    @Override
    public int maxCandidates() {
        return eligibility.isPushdownAvailable() ? Integer.MAX_VALUE : memoryGateway.maxCandidates();
    }
}
