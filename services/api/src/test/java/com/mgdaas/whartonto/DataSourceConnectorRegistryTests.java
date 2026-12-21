package com.mgdaas.whartonto;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.adapter.ConnectionTestResult;
import com.mgdaas.whartonto.integration.adapter.DataSourceConfig;
import com.mgdaas.whartonto.integration.adapter.DataSourceConnectorRegistry;
import com.mgdaas.whartonto.integration.adapter.DiscoveredSchema;
import com.mgdaas.whartonto.integration.adapter.IntegrationAdapter;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataSourceConnectorRegistryTests {
    @Test
    void selectsTheHighestPriorityConnectorSupportingTheDataSourceType() {
        IntegrationAdapter fallback = adapter(DataSourceType.POSTGRES, 10);
        IntegrationAdapter preferred = adapter(DataSourceType.POSTGRES, 100);
        DataSourceConnectorRegistry registry = new DataSourceConnectorRegistry(List.of(fallback, preferred));

        assertThat(registry.require(new DataSourceConfig(DataSourceType.POSTGRES, "{}", "{}")))
                .isSameAs(preferred);
    }

    @Test
    void rejectsADataSourceTypeWithoutAConnector() {
        DataSourceConnectorRegistry registry = new DataSourceConnectorRegistry(List.of());

        assertThatThrownBy(() -> registry.require(new DataSourceConfig(DataSourceType.REST_API, "{}", "{}")))
                .isInstanceOf(AppException.class)
                .hasMessage("Data source connector is unsupported for type: REST_API")
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo("DATA_SOURCE_CONNECTOR_UNSUPPORTED");
    }

    private IntegrationAdapter adapter(DataSourceType type, int priority) {
        return new IntegrationAdapter() {
            @Override
            public boolean supports(DataSourceConfig config) {
                return config != null && config.getType() == type;
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public ConnectionTestResult testConnection(DataSourceConfig config) {
                throw new UnsupportedOperationException();
            }

            @Override
            public DiscoveredSchema discoverSchema(DataSourceConfig config) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
