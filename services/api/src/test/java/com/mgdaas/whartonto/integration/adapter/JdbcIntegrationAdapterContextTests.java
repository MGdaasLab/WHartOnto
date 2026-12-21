package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcIntegrationAdapterContextTests {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(AdapterComponentScanConfig.class);

    @Test
    void jdbcAdaptersStartInDefaultProfile() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PostgresJdbcIntegrationAdapter.class);
            assertThat(context).hasSingleBean(MySqlJdbcIntegrationAdapter.class);
            assertThat(context).hasSingleBean(OracleJdbcIntegrationAdapter.class);
            assertThat(context).hasSingleBean(SqlServerJdbcIntegrationAdapter.class);
        });
    }

    @Configuration
    @ComponentScan(basePackageClasses = IntegrationAdapter.class)
    static class AdapterComponentScanConfig {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
