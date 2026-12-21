package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

abstract class AbstractJdbcIntegrationAdapter implements IntegrationAdapter {
    private static final int CONNECT_TIMEOUT_SECONDS = 5;
    private static final String[] TABLE_TYPES = {"TABLE", "VIEW"};

    private final ObjectMapper objectMapper;
    private final DataSourceType type;
    private final JdbcDialect dialect;
    private final JdbcConnectionFactory connectionFactory;

    protected AbstractJdbcIntegrationAdapter(ObjectMapper objectMapper, DataSourceType type, JdbcDialect dialect) {
        this(objectMapper, type, dialect, new DriverManagerJdbcConnectionFactory());
    }

    protected AbstractJdbcIntegrationAdapter(
            ObjectMapper objectMapper,
            DataSourceType type,
            JdbcDialect dialect,
            JdbcConnectionFactory connectionFactory
    ) {
        this.objectMapper = objectMapper;
        this.type = type;
        this.dialect = dialect;
        this.connectionFactory = connectionFactory;
    }

    @Override
    public boolean supports(DataSourceConfig config) {
        return config != null
                && config.getType() == type;
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public ConnectionTestResult testConnection(DataSourceConfig config) {
        try (Connection connection = openConnection(config)) {
            boolean successful = connection.isValid(CONNECT_TIMEOUT_SECONDS);
            return new ConnectionTestResult(successful, successful ? "Connection test succeeded" : "Connection test failed");
        } catch (RuntimeException | SQLException exception) {
            return new ConnectionTestResult(false, "Connection test failed");
        }
    }

    @Override
    public DiscoveredSchema discoverSchema(DataSourceConfig config) {
        JdbcConnectionConfig connectionConfig = parseConfig(config);
        JdbcMetadataScope scope = dialect.metadataScope(connectionConfig);
        List<DiscoveredDataset> datasets = new ArrayList<>();

        try (Connection connection = openConnection(connectionConfig)) {
            DatabaseMetaData metadata = connection.getMetaData();
            try (ResultSet tables = metadata.getTables(scope.catalog(), scope.schemaPattern(), "%", TABLE_TYPES)) {
                while (tables.next()) {
                    String tableCatalog = defaultIfBlank(tables.getString("TABLE_CAT"), scope.catalog());
                    String tableSchema = defaultIfBlank(tables.getString("TABLE_SCHEM"), scope.schemaPattern());
                    String tableName = tables.getString("TABLE_NAME");
                    datasets.add(new DiscoveredDataset(
                            tableName,
                            humanizeName(tableName),
                            tableType(tables.getString("TABLE_TYPE")),
                            externalName(tableCatalog, tableSchema, tableName),
                            locatorJson(tableCatalog, tableSchema, tableName),
                            discoverFields(metadata, tableCatalog, tableSchema, tableName)
                    ));
                }
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(dialect.displayName() + " schema discovery failed", exception);
        }

        return new DiscoveredSchema(datasets, rawSchemaJson(scope, datasets.size()));
    }

    private List<DiscoveredField> discoverFields(
            DatabaseMetaData metadata,
            String tableCatalog,
            String tableSchema,
            String tableName
    ) throws SQLException {
        List<DiscoveredField> fields = new ArrayList<>();
        try (ResultSet columns = metadata.getColumns(tableCatalog, tableSchema, tableName, "%")) {
            while (columns.next()) {
                String columnName = columns.getString("COLUMN_NAME");
                String rawType = columns.getString("TYPE_NAME");
                fields.add(new DiscoveredField(
                        columnName,
                        humanizeName(columnName),
                        mapJdbcType(columns.getInt("DATA_TYPE"), rawType),
                        columns.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls,
                        columns.getInt("ORDINAL_POSITION"),
                        rawType
                ));
            }
        }
        return fields;
    }

    private Connection openConnection(DataSourceConfig config) throws SQLException {
        return openConnection(parseConfig(config));
    }

    private Connection openConnection(JdbcConnectionConfig config) throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", required(config.username(), "username"));
        properties.setProperty("password", defaultIfBlank(config.password(), ""));
        dialect.configureProperties(config, properties);
        return connectionFactory.open(dialect.jdbcUrl(config), properties);
    }

    private JdbcConnectionConfig parseConfig(DataSourceConfig config) {
        if (config == null || config.getConfigJson() == null || config.getConfigJson().isBlank()) {
            throw new IllegalArgumentException(dialect.displayName() + " config is required");
        }
        try {
            return objectMapper.readValue(config.getConfigJson(), JdbcConnectionConfig.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(dialect.displayName() + " config is invalid", exception);
        }
    }

    private String rawSchemaJson(JdbcMetadataScope scope, int datasetCount) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (scope.catalog() != null) {
            values.put("catalog", scope.catalog());
        }
        if (scope.schemaPattern() != null) {
            values.put("schema", scope.schemaPattern());
        }
        values.put("datasetCount", datasetCount);
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            return "{}";
        }
    }

    private String mapJdbcType(int sqlType, String rawType) {
        String normalizedRawType = defaultIfBlank(rawType, "").toLowerCase(Locale.ROOT);
        if (normalizedRawType.contains("json") || normalizedRawType.endsWith(" array") || normalizedRawType.startsWith("_")) {
            return "json";
        }
        return switch (sqlType) {
            case Types.BIT, Types.BOOLEAN -> "BOOLEAN";
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER -> "INTEGER";
            case Types.BIGINT -> "LONG";
            case Types.REAL, Types.FLOAT, Types.DOUBLE, Types.NUMERIC, Types.DECIMAL -> "DECIMAL";
            case Types.DATE -> "DATE";
            case Types.TIME, Types.TIME_WITH_TIMEZONE, Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> "DATETIME";
            default -> mapRawType(normalizedRawType);
        };
    }

    private String mapRawType(String normalizedRawType) {
        if (normalizedRawType.contains("bigint") || normalizedRawType.contains("bigserial")) {
            return "LONG";
        }
        if (normalizedRawType.contains("int") || normalizedRawType.contains("serial")) {
            return "INTEGER";
        }
        if (normalizedRawType.contains("number")
                || normalizedRawType.contains("numeric")
                || normalizedRawType.contains("decimal")
                || normalizedRawType.contains("double")
                || normalizedRawType.contains("float")
                || normalizedRawType.contains("money")) {
            return "DECIMAL";
        }
        if (normalizedRawType.equals("date")) {
            return "DATE";
        }
        if (normalizedRawType.contains("time")) {
            return "DATETIME";
        }
        if (normalizedRawType.contains("bool")) {
            return "BOOLEAN";
        }
        return "STRING";
    }

    private String tableType(String tableType) {
        return "VIEW".equalsIgnoreCase(tableType) ? "VIEW" : "TABLE";
    }

    private String externalName(String tableCatalog, String tableSchema, String tableName) {
        String qualifier = defaultIfBlank(tableSchema, tableCatalog);
        return qualifier == null ? tableName : qualifier + "." + tableName;
    }

    private String locatorJson(String tableCatalog, String tableSchema, String tableName) {
        Map<String, String> locator = new LinkedHashMap<>();
        if (tableCatalog != null && !tableCatalog.isBlank()) {
            locator.put("catalog", tableCatalog);
        }
        if (tableSchema != null && !tableSchema.isBlank()) {
            locator.put("schema", tableSchema);
        }
        locator.put("table", tableName);
        try {
            return objectMapper.writeValueAsString(locator);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Dataset locator serialization failed", exception);
        }
    }

    private String humanizeName(String value) {
        String normalized = defaultIfBlank(value, "").replace('_', ' ').trim();
        if (normalized.isBlank()) {
            return value;
        }
        StringBuilder builder = new StringBuilder();
        for (String part : normalized.split("\\s+")) {
            if (part.isBlank()) {
                continue;
            }
            builder.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                builder.append(part.substring(1).toLowerCase(Locale.ROOT));
            }
            builder.append(' ');
        }
        return builder.toString().trim();
    }

    protected String required(String value, String name) {
        String normalized = defaultIfBlank(value, "");
        if (normalized.isBlank()) {
            throw new IllegalArgumentException(dialect.displayName() + " " + name + " is required");
        }
        return normalized;
    }

    protected String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    protected int portOrDefault(JdbcConnectionConfig config) {
        return config.port() == null ? dialect.defaultPort() : config.port();
    }

    protected interface JdbcDialect {
        String displayName();

        int defaultPort();

        String jdbcUrl(JdbcConnectionConfig config);

        JdbcMetadataScope metadataScope(JdbcConnectionConfig config);

        default void configureProperties(JdbcConnectionConfig config, Properties properties) {
        }
    }
}
