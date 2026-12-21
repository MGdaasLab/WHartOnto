package com.mgdaas.whartonto.analysis.sql;

import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.SystemTimestamps;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 判定一次聚合能否被 PostgreSQL SQL 引擎完整表达。
 *
 * <p>不在 PostgreSQL、开关关闭、或存在无法精确下推的谓词（系统时间戳字面量解析失败、
 * 数值属性却给了字符串比较值）时返回 false，由路由回落到内存参考实现。
 * 数据库产品只在首次调用时探测一次。
 */
@Component
public class AggregationSqlEligibility {
    private static final Logger LOGGER = LoggerFactory.getLogger(AggregationSqlEligibility.class);
    private static final Set<String> NUMERIC_TYPES = Set.of(
            "integer", "long", "number", "decimal", "float", "double"
    );

    private final AggregationPushdownProperties properties;
    private final DataSource dataSource;
    private volatile Boolean postgres;

    public AggregationSqlEligibility(AggregationPushdownProperties properties, DataSource dataSource) {
        this.properties = properties;
        this.dataSource = dataSource;
    }

    public boolean isEligible(AggregationValidator.ValidatedAggregation validated, ValidatedObjectQuery where) {
        if (!isPushdownAvailable()) {
            return false;
        }
        AggregationGroupBy groupBy = validated.groupBy();
        if (groupBy != null && !("PROPERTY".equals(upper(groupBy.type()))
                || "DATE_BUCKET".equals(upper(groupBy.type())))) {
            return false;
        }
        return where == null || expressionsEligible(where.where(), where.properties());
    }

    /** 开关开启且数据库为 PostgreSQL 时，本引擎可服务聚合请求。 */
    public boolean isPushdownAvailable() {
        return properties.isPushdownEnabled() && isPostgres();
    }

    private boolean expressionsEligible(QueryExpression expression, Map<String, OntologyProperty> properties) {
        if (expression == null) {
            return true;
        }
        if ("GROUP".equals(expression.kind())) {
            return expression.children().stream()
                    .allMatch(child -> expressionsEligible(child, properties));
        }
        String property = expression.property();
        if (SystemTimestamps.CREATED_AT.equals(property) || SystemTimestamps.UPDATED_AT.equals(property)) {
            return SystemTimestampValues.parse(expression.value()).isPresent();
        }
        OntologyProperty declared = properties.get(property);
        if (declared == null || !NUMERIC_TYPES.contains(dataType(declared))) {
            return true;
        }
        if ("EXISTS".equals(expression.operator())) {
            return true;
        }
        return numericValues(expression);
    }

    private boolean numericValues(QueryExpression expression) {
        if ("IN".equals(expression.operator())) {
            return expression.value() != null && expression.value().isArray() && allNumbers(expression);
        }
        return expression.value() != null && expression.value().isNumber();
    }

    private boolean allNumbers(QueryExpression expression) {
        for (var element : expression.value()) {
            if (!element.isNumber()) {
                return false;
            }
        }
        return true;
    }

    private boolean isPostgres() {
        Boolean cached = postgres;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (postgres == null) {
                postgres = detectPostgres();
            }
            return postgres;
        }
    }

    private boolean detectPostgres() {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
        } catch (Exception exception) {
            LOGGER.warn("Aggregation pushdown disabled: cannot detect database product", exception);
            return false;
        }
    }

    private String dataType(OntologyProperty property) {
        return property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT);
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
