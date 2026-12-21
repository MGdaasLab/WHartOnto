package com.mgdaas.whartonto.integration.adapter;

import com.mgdaas.whartonto.common.error.AppException;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Component
public class DataSourceConnectorRegistry {
    private final List<IntegrationAdapter> adapters;

    public DataSourceConnectorRegistry(List<IntegrationAdapter> adapters) {
        this.adapters = adapters.stream()
                .sorted(Comparator.comparingInt(IntegrationAdapter::priority).reversed())
                .toList();
    }

    public IntegrationAdapter require(DataSourceConfig config) {
        return adapters.stream()
                .filter(adapter -> adapter.supports(config))
                .findFirst()
                .orElseThrow(() -> new AppException(
                        "DATA_SOURCE_CONNECTOR_UNSUPPORTED",
                        "Data source connector is unsupported for type: " + config.getType()
                ));
    }
}
