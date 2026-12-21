package com.mgdaas.whartonto.analysis.sql;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 聚合下推引擎配置。
 *
 * <p>默认开启：PostgreSQL 上的聚合走 SQL 分桶，不再受 10k 候选集上限约束。关闭后整体回落
 * 内存参考实现（排障用；大对象类型会重新报 {@code OBJECT_QUERY_TOO_BROAD}）。
 */
@ConfigurationProperties("whartonto.analysis.aggregation")
public class AggregationPushdownProperties {
    private boolean pushdownEnabled = true;
    private int queryTimeoutSeconds = 30;

    public boolean isPushdownEnabled() {
        return pushdownEnabled;
    }

    public void setPushdownEnabled(boolean pushdownEnabled) {
        this.pushdownEnabled = pushdownEnabled;
    }

    public int getQueryTimeoutSeconds() {
        return queryTimeoutSeconds;
    }

    public void setQueryTimeoutSeconds(int queryTimeoutSeconds) {
        this.queryTimeoutSeconds = queryTimeoutSeconds;
    }
}
