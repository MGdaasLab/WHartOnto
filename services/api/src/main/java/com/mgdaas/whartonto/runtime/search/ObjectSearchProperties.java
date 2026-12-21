package com.mgdaas.whartonto.runtime.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("whartonto.runtime.search")
public class ObjectSearchProperties {
    private boolean enabled;
    private URI baseUri = URI.create("http://localhost:9200");
    private String index = "whartonto-objects-v1";
    private String alias = "whartonto-objects";
    private Duration connectTimeout = Duration.ofSeconds(3);
    private Duration requestTimeout = Duration.ofSeconds(5);
    private Duration pollInterval = Duration.ofSeconds(5);
    private int batchSize = 200;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public URI getBaseUri() { return baseUri; }
    public void setBaseUri(URI baseUri) { this.baseUri = baseUri; }
    public String getIndex() { return index; }
    public void setIndex(String index) { this.index = index; }
    public String getAlias() { return alias; }
    public void setAlias(String alias) { this.alias = alias; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }
    public Duration getPollInterval() { return pollInterval; }
    public void setPollInterval(Duration pollInterval) { this.pollInterval = pollInterval; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
}
