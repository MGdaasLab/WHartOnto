package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Properties;

@Component
@Profile("!test")
public class OracleJdbcIntegrationAdapter extends AbstractJdbcIntegrationAdapter {
    private static final int DEFAULT_PORT = 1521;

    @Autowired
    public OracleJdbcIntegrationAdapter(ObjectMapper objectMapper) {
        super(objectMapper, DataSourceType.ORACLE, new OracleDialect());
    }

    OracleJdbcIntegrationAdapter(ObjectMapper objectMapper, JdbcConnectionFactory connectionFactory) {
        super(objectMapper, DataSourceType.ORACLE, new OracleDialect(), connectionFactory);
    }

    private static final class OracleDialect implements JdbcDialect {
        @Override
        public String displayName() {
            return "Oracle";
        }

        @Override
        public int defaultPort() {
            return DEFAULT_PORT;
        }

        @Override
        public String jdbcUrl(JdbcConnectionConfig config) {
            return "jdbc:oracle:thin:@//" + required(config.host(), "host") + ":" + port(config) + "/" + required(config.database(), "database");
        }

        @Override
        public JdbcMetadataScope metadataScope(JdbcConnectionConfig config) {
            String schema = config.schema() == null || config.schema().isBlank() ? required(config.username(), "username") : config.schema();
            return new JdbcMetadataScope(null, schema.trim().toUpperCase(Locale.ROOT));
        }

        @Override
        public void configureProperties(JdbcConnectionConfig config, Properties properties) {
            properties.setProperty("oracle.net.CONNECT_TIMEOUT", "5000");
        }

        private int port(JdbcConnectionConfig config) {
            return config.port() == null ? DEFAULT_PORT : config.port();
        }

        private String required(String value, String name) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Oracle " + name + " is required");
            }
            return value.trim();
        }
    }
}
