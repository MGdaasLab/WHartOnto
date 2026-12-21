package com.mgdaas.whartonto.analysis.service;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.query.ObjectAggregateGateway;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.query.ObjectQueryValidator;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 聚合服务:权限校验 → 请求校验 → 委托引擎网关执行。
 * 引擎选择与执行语义见 {@link ObjectAggregateGateway};结果契约由各引擎的契约测试钉住。
 *
 * <p>WHONTO-38 Task 6 数据级授权(计算之前全部完成,fail-fast 不算错统计):
 * <ol>
 *   <li>类型可见性:OBJECT_TYPE_DENY ⇒ ONTOLOGY_OBJECT_TYPE_NOT_FOUND,与"类型不存在"不可区分
 *       (同 ObjectQueryService.rowFilter 语义);</li>
 *   <li>属性可引用校验:metrics(SUM/AVG/CONDITIONAL_COUNT 的 property)、groupBy.property、
 *       timeWindow.property、where 谓词树引用的每个声明属性,必须通过
 *       profile.propertyViewable(propertyId);否则 PROPERTY_NOT_ACCESSIBLE。
 *       请求携带的是属性 code,经 validated.properties()(请求处理时已装载)映射到 id 校验,
 *       不引入 N+1;updatedAt/createdAt 为系统列(映射不到声明属性),天然可引用;</li>
 *   <li>行过滤:候选/下推查询注入 RowVisibilityFilter 谓词,统计不含不可见行。</li>
 * </ol>
 * unrestricted 直通:propertyViewable/typeVisible 均为内存集合判定。
 */
@Service
public class ObjectAggregationService {
    private final ProjectAuthorizationService authorization;
    private final ObjectQueryValidator queryValidator;
    private final AggregationValidator aggregationValidator;
    private final ObjectAggregateGateway gateway;
    private final DataAccessEvaluator dataAccessEvaluator;

    public ObjectAggregationService(ProjectAuthorizationService authorization,
                                     ObjectQueryValidator queryValidator,
                                     AggregationValidator aggregationValidator,
                                     ObjectAggregateGateway gateway,
                                     DataAccessEvaluator dataAccessEvaluator) {
        this.authorization = authorization;
        this.queryValidator = queryValidator;
        this.aggregationValidator = aggregationValidator;
        this.gateway = gateway;
        this.dataAccessEvaluator = dataAccessEvaluator;
    }

    @Transactional(readOnly = true)
    public AggregationResult aggregate(UUID projectId, AggregationRequest request) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.OBJECT_EXPLORE);
        AggregationValidator.ValidatedAggregation validated = aggregationValidator.validate(projectId, request);
        ValidatedObjectQuery where = request.where() == null ? null : queryValidator.validate(projectId, request.where());

        // WHONTO-38 Task 6:同一 (project, user) 画像同时驱动类型可见性、属性可引用校验与行过滤
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, CurrentUserContext.requireUserId());
        if (!profile.typeVisible(request.objectTypeId())) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        validatePropertyAccessibility(validated, where, profile);
        RowVisibilityFilter.Fragment filter = RowVisibilityFilter.sqlFragment(profile).orElse(null);
        return gateway.aggregate(projectId, request.objectTypeId(), validated, where, filter);
    }

    /** fail-fast 属性校验:请求引用的每个声明属性(含 where 谓词树)都不得在 View-DENY 集。 */
    private void validatePropertyAccessibility(AggregationValidator.ValidatedAggregation validated,
                                               ValidatedObjectQuery where,
                                               DataAccessProfile profile) {
        Map<String, OntologyProperty> properties = validated.properties();
        for (AggregationMetric metric : validated.metrics()) {
            if (metric.property() != null && !"COUNT".equals(upper(metric.type()))) {
                requireViewable(properties, metric.property(), profile);
            }
        }
        AggregationGroupBy groupBy = validated.groupBy();
        if (groupBy != null && groupBy.property() != null) {
            requireViewable(properties, groupBy.property(), profile);
        }
        AggregationTimeWindow timeWindow = validated.timeWindow();
        if (timeWindow != null && timeWindow.property() != null) {
            requireViewable(properties, timeWindow.property(), profile);
        }
        if (where != null) {
            validateExpression(where.where(), properties, profile);
        }
    }

    private void validateExpression(QueryExpression expression,
                                    Map<String, OntologyProperty> properties,
                                    DataAccessProfile profile) {
        if (expression == null) {
            return;
        }
        if ("GROUP".equals(expression.kind())) {
            List<QueryExpression> children = expression.children() == null ? List.of() : expression.children();
            for (QueryExpression child : children) {
                validateExpression(child, properties, profile);
            }
            return;
        }
        if (expression.property() != null) {
            requireViewable(properties, expression.property(), profile);
        }
    }

    /** updatedAt/createdAt 是系统列而非声明属性:映射不到时视为天然可引用。 */
    private void requireViewable(Map<String, OntologyProperty> properties, String code, DataAccessProfile profile) {
        OntologyProperty declared = properties.get(code);
        if (declared == null || declared.getId() == null) {
            return;
        }
        if (!profile.propertyViewable(declared.getId())) {
            throw new AppException("PROPERTY_NOT_ACCESSIBLE", "Property is not accessible: " + code);
        }
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
