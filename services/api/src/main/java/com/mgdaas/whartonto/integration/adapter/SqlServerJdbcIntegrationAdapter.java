package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!test")
public class SqlServerJdbcIntegrationAdapter extends AbstractJdbcIntegrationAdapter {
    private static final String DEFAULT_SCHEMA = "dbo";
    private static final int DEFAULT_PORT = 1433;

    @Autowired
    public SqlServerJdbcIntegrationAdapter(ObjectMapper objectMapper) {
        super(objectMapper, DataSourceType.SQLSERVER, new SqlServerDialect());
    }

    SqlServerJdbcIntegrationAdapter(ObjectMapper objectMapper, JdbcConnectionFactory connectionFactory) {
        super(objectMapper, DataSourceType.SQLSERVER, new SqlServerDialect(), connectionFactory);
    }

    private static final class SqlServerDialect implements JdbcDialect {
        @Override
        public String displayName() {
            return "SQL Server";
        }

        @Override
        public int defaultPort() {
            return DEFAULT_PORT;
        }

        @Override
        public String jdbcUrl(JdbcConnectionConfig config) {
            return "jdbc:sqlserver://" + required(config.host(), "host") + ":" + port(config)
                    + ";databaseName=" + required(config.database(), "database")
                    + ";encrypt=" + encrypt(config);
        }

        @Override
        public JdbcMetadataScope metadataScope(JdbcConnectionConfig config) {
            String schema = config.schema() == null || config.schema().isBlank() ? DEFAULT_SCHEMA : config.schema().trim();
            return new JdbcMetadataScope(required(config.database(), "database"), schema);
        }

        private int port(JdbcConnectionConfig config) {
            return config.port() == null ? DEFAULT_PORT : config.port();
        }

        private String encrypt(JdbcConnectionConfig config) {
            return "disable".equalsIgnoreCase(config.sslMode()) ? "false" : "true";
        }

        private String required(String value, String name) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("SQL Server " + name + " is required");
            }
            return value.trim();
        }
    }
}
