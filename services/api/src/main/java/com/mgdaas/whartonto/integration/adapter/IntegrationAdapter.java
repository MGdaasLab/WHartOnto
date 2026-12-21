package com.mgdaas.whartonto.integration.adapter;

public interface IntegrationAdapter {
    boolean supports(DataSourceConfig config);

    default int priority() {
        return 0;
    }

    ConnectionTestResult testConnection(DataSourceConfig config);

    DiscoveredSchema discoverSchema(DataSourceConfig config);
}
