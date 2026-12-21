package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import com.mgdaas.whartonto.integration.service.DataSourceSecretService;
import com.mgdaas.whartonto.runtime.config.FunnelWorkerProperties;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

@Component
public class JdbcStagingRowReader implements StagingRowReader {
    private static final int FETCH_SIZE = 500;
    private static final Set<String> LOCATOR_KEYS = Set.of("catalog", "schema", "table");
    private static final ObjectMapper LOCATOR_MAPPER = new ObjectMapper();

    private final IntegrationMapper integrationMapper;
    private final DataSourceSecretService secretService;
    private final ObjectMapper objectMapper;
    private final FunnelWorkerProperties properties;

    public JdbcStagingRowReader(
            IntegrationMapper integrationMapper,
            DataSourceSecretService secretService,
            ObjectMapper objectMapper,
            FunnelWorkerProperties properties
    ) {
        this.integrationMapper = integrationMapper;
        this.secretService = secretService;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public void read(FunnelPreflight preflight, Consumer<StagingRow> consumer) {
        DataDataset dataset = integrationMapper.findDataset(
                        preflight.datasetVersion().getProjectId(),
                        preflight.datasetVersion().getDatasetId()
                )
                .orElseThrow(() -> failure("Dataset not found", null));
        DataSource source = integrationMapper.findDataSource(dataset.getProjectId(), dataset.getDataSourceId())
                .orElseThrow(() -> failure("Data source not found", null));
        JsonNode config = parseObject(secretService.reconstructConfig(source), "Data source config is invalid");
        List<DataField> fields = requestedFields(preflight);

        try (Connection connection = open(source.getType(), config)) {
            connection.setReadOnly(true);
            if (source.getType() == DataSourceType.POSTGRES) {
                connection.setAutoCommit(false);
            }
            String quote = connection.getMetaData().getIdentifierQuoteString();
            String sql = buildSelectSql(preflight.datasetVersion().getDataLocatorJson(), fields, quote);
            try (PreparedStatement statement = connection.prepareStatement(
                    sql,
                    ResultSet.TYPE_FORWARD_ONLY,
                    ResultSet.CONCUR_READ_ONLY
            )) {
                statement.setFetchSize(FETCH_SIZE);
                statement.setQueryTimeout(Math.max(1, Math.toIntExact(properties.getQueryTimeout().toSeconds())));
                try (ResultSet resultSet = statement.executeQuery()) {
                    long rowNumber = 0;
                    while (resultSet.next()) {
                        rowNumber++;
                        Map<String, Object> values = new LinkedHashMap<>();
                        for (int index = 0; index < fields.size(); index++) {
                            values.put(fields.get(index).getCode(), resultSet.getObject(index + 1));
                        }
                        consumer.accept(new StagingRow(rowNumber, values));
                    }
                }
            }
        } catch (FunnelDataException exception) {
            throw exception;
        } catch (SQLException | RuntimeException exception) {
            throw failure("Staging dataset could not be read", exception);
        }
    }

    public static String buildSelectSql(String locatorJson, List<DataField> fields, String quoteString) {
        JsonNode locator = parseLocator(locatorJson);
        List<String> segments = new ArrayList<>();
        addLocatorSegment(locator, "catalog", false, segments);
        addLocatorSegment(locator, "schema", false, segments);
        addLocatorSegment(locator, "table", true, segments);
        if (fields == null || fields.isEmpty()) {
            throw new IllegalArgumentException("At least one mapped field is required");
        }
        String openingQuote = quoteString == null || quoteString.isBlank() ? "\"" : quoteString.trim();
        String closingQuote = "[".equals(openingQuote) ? "]" : openingQuote;
        String columns = distinctFields(fields).stream()
                .map(DataField::getCode)
                .map(code -> quote(code, openingQuote, closingQuote))
                .reduce((left, right) -> left + ", " + right)
                .orElseThrow();
        String table = segments.stream()
                .map(segment -> quote(segment, openingQuote, closingQuote))
                .reduce((left, right) -> left + "." + right)
                .orElseThrow();
        return "SELECT " + columns + " FROM " + table;
    }

    public static List<DataField> requestedFields(FunnelPreflight preflight) {
        List<DataField> requestedFields = new ArrayList<>(preflight.sourceFields());
        requestedFields.addAll(preflight.linkSourceFields());
        if (preflight.datasetVersion() != null
                && preflight.datasetVersion().getBatchMode() == DatasetBatchMode.UPSERT_DELTA
                && preflight.operationField() != null) {
            requestedFields.add(preflight.operationField());
        }
        return distinctFields(requestedFields);
    }

    private Connection open(DataSourceType type, JsonNode config) throws SQLException {
        String host = requiredText(config, "host");
        String database = requiredText(config, "database");
        String username = requiredText(config, "username");
        String password = optionalText(config, "password", "");
        Integer configuredPort = config.hasNonNull("port") ? config.get("port").asInt() : null;
        int port = configuredPort == null ? defaultPort(type) : configuredPort;
        String sslMode = optionalText(config, "sslMode", "");
        Properties properties = new Properties();
        properties.setProperty("user", username);
        properties.setProperty("password", password);
        String jdbcUrl = switch (type) {
            case POSTGRES -> {
                properties.setProperty("connectTimeout", "5");
                properties.setProperty("sslmode", sslMode.isBlank() ? "prefer" : sslMode);
                yield "jdbc:postgresql://" + host + ":" + port + "/" + database;
            }
            case MYSQL -> {
                properties.setProperty("connectTimeout", "5000");
                properties.setProperty("socketTimeout", "5000");
                properties.setProperty("sslMode", mysqlSslMode(sslMode));
                properties.setProperty("useCursorFetch", "true");
                properties.setProperty("useServerPrepStmts", "true");
                yield "jdbc:mysql://" + host + ":" + port + "/" + database;
            }
            case ORACLE -> {
                properties.setProperty("oracle.net.CONNECT_TIMEOUT", "5000");
                yield "jdbc:oracle:thin:@//" + host + ":" + port + "/" + database;
            }
            case SQLSERVER -> "jdbc:sqlserver://" + host + ":" + port
                    + ";databaseName=" + database
                    + ";encrypt=" + !"disable".equalsIgnoreCase(sslMode);
            default -> throw failure("Data source type " + type + " is not JDBC-readable", null);
        };
        return DriverManager.getConnection(jdbcUrl, properties);
    }

    private int defaultPort(DataSourceType type) {
        return switch (type) {
            case POSTGRES -> 5432;
            case MYSQL -> 3306;
            case ORACLE -> 1521;
            case SQLSERVER -> 1433;
            default -> throw failure("Data source type " + type + " is not JDBC-readable", null);
        };
    }

    private String mysqlSslMode(String sslMode) {
        return switch (sslMode.toUpperCase(Locale.ROOT)) {
            case "DISABLE" -> "DISABLED";
            case "REQUIRE" -> "REQUIRED";
            case "" -> "PREFERRED";
            default -> sslMode.toUpperCase(Locale.ROOT);
        };
    }

    private JsonNode parseObject(String json, String message) {
        try {
            JsonNode value = objectMapper.readTree(json);
            if (value != null && value.isObject()) {
                return value;
            }
        } catch (JsonProcessingException ignored) {
            // Converted to the stable Funnel error below.
        }
        throw failure(message, null);
    }

    private static JsonNode parseLocator(String json) {
        try {
            JsonNode locator = LOCATOR_MAPPER.readTree(json);
            if (locator == null || !locator.isObject()) {
                throw new IllegalArgumentException("Dataset locator must be a JSON object");
            }
            locator.fieldNames().forEachRemaining(key -> {
                if (!LOCATOR_KEYS.contains(key)) {
                    throw new IllegalArgumentException("Unsupported dataset locator key " + key);
                }
            });
            return locator;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Dataset locator is invalid", exception);
        }
    }

    private static void addLocatorSegment(JsonNode locator, String key, boolean required, List<String> segments) {
        JsonNode value = locator.get(key);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            if (required) {
                throw new IllegalArgumentException("Dataset locator " + key + " is required");
            }
            return;
        }
        if (!value.isTextual() || value.asText().indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Dataset locator " + key + " is invalid");
        }
        segments.add(value.asText());
    }

    private static String quote(String identifier, String openingQuote, String closingQuote) {
        if (identifier == null || identifier.isBlank() || identifier.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("SQL identifier is invalid");
        }
        return openingQuote + identifier.replace(closingQuote, closingQuote + closingQuote) + closingQuote;
    }

    private static List<DataField> distinctFields(List<DataField> fields) {
        Map<String, DataField> distinct = new LinkedHashMap<>();
        for (DataField field : fields) {
            if (field == null || field.getCode() == null || field.getCode().isBlank()) {
                throw new IllegalArgumentException("Mapped field code is required");
            }
            distinct.putIfAbsent(field.getCode(), field);
        }
        return List.copyOf(distinct.values());
    }

    private String requiredText(JsonNode config, String field) {
        String value = optionalText(config, field, "");
        if (value.isBlank()) {
            throw failure("Data source " + field + " is required", null);
        }
        return value;
    }

    private String optionalText(JsonNode config, String field, String fallback) {
        JsonNode value = config.get(field);
        return value == null || value.isNull() ? fallback : value.asText().trim();
    }

    private FunnelDataException failure(String message, Throwable cause) {
        return new FunnelDataException("FUNNEL_STAGING_READ_FAILED", message, 0, cause);
    }
}
