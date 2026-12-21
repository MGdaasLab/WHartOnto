package com.mgdaas.whartonto.runtime.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("whartonto.runtime.funnel")
public class FunnelWorkerProperties {
    private boolean enabled = true;
    private Duration pollInterval = Duration.ofSeconds(5);
    private int batchSize = 10;
    private Duration queryTimeout = Duration.ofSeconds(60);
    private Duration heartbeatInterval = Duration.ofMinutes(1);
    private Duration staleRunTimeout = Duration.ofMinutes(30);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Duration getPollInterval() { return pollInterval; }
    public void setPollInterval(Duration pollInterval) { this.pollInterval = pollInterval; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public Duration getQueryTimeout() { return queryTimeout; }
    public void setQueryTimeout(Duration queryTimeout) { this.queryTimeout = queryTimeout; }
    public Duration getHeartbeatInterval() { return heartbeatInterval; }
    public void setHeartbeatInterval(Duration heartbeatInterval) { this.heartbeatInterval = heartbeatInterval; }
    public Duration getStaleRunTimeout() { return staleRunTimeout; }
    public void setStaleRunTimeout(Duration staleRunTimeout) { this.staleRunTimeout = staleRunTimeout; }
}
