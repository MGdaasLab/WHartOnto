package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!test")
public class PostgresJdbcIntegrationAdapter extends AbstractJdbcIntegrationAdapter {
    private static final String DEFAULT_SCHEMA = "public";
    private static final int DEFAULT_PORT = 5432;

    @Autowired
    public PostgresJdbcIntegrationAdapter(ObjectMapper objectMapper) {
        super(objectMapper, DataSourceType.POSTGRES, new PostgresDialect());
    }

    PostgresJdbcIntegrationAdapter(ObjectMapper objectMapper, JdbcConnectionFactory connectionFactory) {
        super(objectMapper, DataSourceType.POSTGRES, new PostgresDialect(), connectionFactory);
    }

    private static final class PostgresDialect implements JdbcDialect {
        @Override
        public String displayName() {
            return "PostgreSQL";
        }

        @Override
        public int defaultPort() {
            return DEFAULT_PORT;
        }

        @Override
        public String jdbcUrl(JdbcConnectionConfig config) {
            String host = requireHost(config);
            String database = requireDatabase(config);
            int port = config.port() == null ? DEFAULT_PORT : config.port();
            return "jdbc:postgresql://" + host + ":" + port + "/" + database;
        }

        @Override
        public JdbcMetadataScope metadataScope(JdbcConnectionConfig config) {
            String schema = config.schema() == null || config.schema().isBlank() ? DEFAULT_SCHEMA : config.schema().trim();
            return new JdbcMetadataScope(null, schema);
        }

        @Override
        public void configureProperties(JdbcConnectionConfig config, java.util.Properties properties) {
            properties.setProperty("connectTimeout", "5");
            properties.setProperty("sslmode", config.sslMode() == null || config.sslMode().isBlank() ? "prefer" : config.sslMode().trim());
        }

        private String requireHost(JdbcConnectionConfig config) {
            if (config.host() == null || config.host().isBlank()) {
                throw new IllegalArgumentException("PostgreSQL host is required");
            }
            return config.host().trim();
        }

        private String requireDatabase(JdbcConnectionConfig config) {
            if (config.database() == null || config.database().isBlank()) {
                throw new IllegalArgumentException("PostgreSQL database is required");
            }
            return config.database().trim();
        }
    }
}
