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
public class MySqlJdbcIntegrationAdapter extends AbstractJdbcIntegrationAdapter {
    private static final int DEFAULT_PORT = 3306;

    @Autowired
    public MySqlJdbcIntegrationAdapter(ObjectMapper objectMapper) {
        super(objectMapper, DataSourceType.MYSQL, new MySqlDialect());
    }

    MySqlJdbcIntegrationAdapter(ObjectMapper objectMapper, JdbcConnectionFactory connectionFactory) {
        super(objectMapper, DataSourceType.MYSQL, new MySqlDialect(), connectionFactory);
    }

    private static final class MySqlDialect implements JdbcDialect {
        @Override
        public String displayName() {
            return "MySQL";
        }

        @Override
        public int defaultPort() {
            return DEFAULT_PORT;
        }

        @Override
        public String jdbcUrl(JdbcConnectionConfig config) {
            return "jdbc:mysql://" + required(config.host(), "host") + ":" + port(config) + "/" + required(config.database(), "database");
        }

        @Override
        public JdbcMetadataScope metadataScope(JdbcConnectionConfig config) {
            return new JdbcMetadataScope(required(config.database(), "database"), null);
        }

        @Override
        public void configureProperties(JdbcConnectionConfig config, Properties properties) {
            properties.setProperty("connectTimeout", "5000");
            properties.setProperty("socketTimeout", "5000");
            String sslMode = config.sslMode() == null || config.sslMode().isBlank()
                    ? "PREFERRED"
                    : config.sslMode().trim().toUpperCase(Locale.ROOT);
            properties.setProperty("sslMode", switch (sslMode) {
                case "DISABLE" -> "DISABLED";
                case "REQUIRE" -> "REQUIRED";
                default -> "PREFERRED";
            });
        }

        private int port(JdbcConnectionConfig config) {
            return config.port() == null ? DEFAULT_PORT : config.port();
        }

        private String required(String value, String name) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("MySQL " + name + " is required");
            }
            return value.trim();
        }
    }
}
