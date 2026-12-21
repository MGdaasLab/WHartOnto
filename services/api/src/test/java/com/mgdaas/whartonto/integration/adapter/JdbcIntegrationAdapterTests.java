package com.mgdaas.whartonto.integration.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcIntegrationAdapterTests {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void databaseAdaptersSupportOnlyTheirSourceType() {
        List<IntegrationAdapter> adapters = List.of(
                new PostgresJdbcIntegrationAdapter(objectMapper),
                new MySqlJdbcIntegrationAdapter(objectMapper),
                new OracleJdbcIntegrationAdapter(objectMapper),
                new SqlServerJdbcIntegrationAdapter(objectMapper)
        );

        for (IntegrationAdapter adapter : adapters) {
            assertThat(adapter.priority()).isEqualTo(100);
        }

        assertThat(adapters.get(0).supports(config(DataSourceType.POSTGRES, "{}"))).isTrue();
        assertThat(adapters.get(1).supports(config(DataSourceType.MYSQL, "{}"))).isTrue();
        assertThat(adapters.get(2).supports(config(DataSourceType.ORACLE, "{}"))).isTrue();
        assertThat(adapters.get(3).supports(config(DataSourceType.SQLSERVER, "{}"))).isTrue();

        assertThat(adapters.get(1).supports(config(DataSourceType.POSTGRES, "{}"))).isFalse();
        assertThat(adapters.get(2).supports(config(DataSourceType.POSTGRES, "{}"))).isFalse();
    }

    @Test
    void mysqlAdapterDiscoversTablesFromDatabaseCatalog() {
        RecordingConnectionFactory connectionFactory = new RecordingConnectionFactory(
                List.of(row(
                        "TABLE_CAT", "sales",
                        "TABLE_SCHEM", null,
                        "TABLE_NAME", "customer_order",
                        "TABLE_TYPE", "TABLE"
                )),
                Map.of("customer_order", List.of(
                        row(
                                "COLUMN_NAME", "id",
                                "TYPE_NAME", "BIGINT",
                                "DATA_TYPE", Types.BIGINT,
                                "NULLABLE", DatabaseMetaData.columnNoNulls,
                                "ORDINAL_POSITION", 1
                        ),
                        row(
                                "COLUMN_NAME", "total_amount",
                                "TYPE_NAME", "DECIMAL",
                                "DATA_TYPE", Types.DECIMAL,
                                "NULLABLE", DatabaseMetaData.columnNullable,
                                "ORDINAL_POSITION", 2
                        )
                ))
        );
        MySqlJdbcIntegrationAdapter adapter = new MySqlJdbcIntegrationAdapter(objectMapper, connectionFactory);

        DiscoveredSchema schema = adapter.discoverSchema(config(
                DataSourceType.MYSQL,
                """
                        {"host":"db.internal","port":3307,"database":"sales","username":"app","password":"secret","sslMode":"require"}
                        """
        ));

        assertThat(connectionFactory.jdbcUrl).isEqualTo("jdbc:mysql://db.internal:3307/sales");
        assertThat(connectionFactory.properties).containsEntry("user", "app");
        assertThat(connectionFactory.properties).containsEntry("password", "secret");
        assertThat(connectionFactory.tableCatalog).isEqualTo("sales");
        assertThat(connectionFactory.tableSchemaPattern).isNull();
        assertThat(schema.getDatasets()).hasSize(1);
        DiscoveredDataset dataset = schema.getDatasets().getFirst();
        assertThat(dataset.getCode()).isEqualTo("customer_order");
        assertThat(dataset.getName()).isEqualTo("Customer Order");
        assertThat(dataset.getDatasetType()).isEqualTo("TABLE");
        assertThat(dataset.getExternalName()).isEqualTo("sales.customer_order");
        assertThat(dataset.getLocatorJson()).isEqualTo(
                "{\"catalog\":\"sales\",\"table\":\"customer_order\"}"
        );
        assertThat(dataset.getFields()).extracting(DiscoveredField::getCode).containsExactly("id", "total_amount");
        assertThat(dataset.getFields()).extracting(DiscoveredField::getDataType).containsExactly("LONG", "DECIMAL");
    }

    @Test
    void oracleAdapterUsesConfiguredSchemaAndThinServiceUrl() {
        RecordingConnectionFactory connectionFactory = new RecordingConnectionFactory(
                List.of(row(
                        "TABLE_CAT", null,
                        "TABLE_SCHEM", "FINANCE",
                        "TABLE_NAME", "INVOICE",
                        "TABLE_TYPE", "VIEW"
                )),
                Map.of("INVOICE", List.of(row(
                        "COLUMN_NAME", "CREATED_AT",
                        "TYPE_NAME", "TIMESTAMP",
                        "DATA_TYPE", Types.TIMESTAMP,
                        "NULLABLE", DatabaseMetaData.columnNullable,
                        "ORDINAL_POSITION", 1
                )))
        );
        OracleJdbcIntegrationAdapter adapter = new OracleJdbcIntegrationAdapter(objectMapper, connectionFactory);

        DiscoveredSchema schema = adapter.discoverSchema(config(
                DataSourceType.ORACLE,
                """
                        {"host":"oracle.internal","database":"orclpdb1","schema":"finance","username":"app","password":"secret"}
                        """
        ));

        assertThat(connectionFactory.jdbcUrl).isEqualTo("jdbc:oracle:thin:@//oracle.internal:1521/orclpdb1");
        assertThat(connectionFactory.tableCatalog).isNull();
        assertThat(connectionFactory.tableSchemaPattern).isEqualTo("FINANCE");
        DiscoveredDataset dataset = schema.getDatasets().getFirst();
        assertThat(dataset.getDatasetType()).isEqualTo("VIEW");
        assertThat(dataset.getExternalName()).isEqualTo("FINANCE.INVOICE");
        assertThat(dataset.getLocatorJson()).isEqualTo(
                "{\"schema\":\"FINANCE\",\"table\":\"INVOICE\"}"
        );
        assertThat(dataset.getFields()).extracting(DiscoveredField::getDataType).containsExactly("DATETIME");
    }

    @Test
    void sqlServerAdapterUsesDboDefaultSchemaAndDatabaseNameUrl() {
        RecordingConnectionFactory connectionFactory = new RecordingConnectionFactory(List.of(), Map.of());
        SqlServerJdbcIntegrationAdapter adapter = new SqlServerJdbcIntegrationAdapter(objectMapper, connectionFactory);

        ConnectionTestResult result = adapter.testConnection(config(
                DataSourceType.SQLSERVER,
                """
                        {"host":"sql.internal","database":"warehouse","username":"app","password":"secret","sslMode":"disable"}
                        """
        ));

        assertThat(result.isSuccessful()).isTrue();
        assertThat(connectionFactory.jdbcUrl)
                .isEqualTo("jdbc:sqlserver://sql.internal:1433;databaseName=warehouse;encrypt=false");
        assertThat(connectionFactory.properties).containsEntry("user", "app");
    }

    @Test
    void permissiveJdbcDriversAreBundledAndRestrictedDriversAreExternalized() throws Exception {
        assertThat(Class.forName("org.postgresql.Driver")).isNotNull();
        assertThat(Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver")).isNotNull();
        assertThatThrownBy(() -> Class.forName("com.mysql.cj.jdbc.Driver"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("oracle.jdbc.OracleDriver"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    private DataSourceConfig config(DataSourceType type, String configJson) {
        return new DataSourceConfig(type, configJson, "{}");
    }

    private static Map<String, Object> row(Object... values) {
        Map<String, Object> row = new HashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            row.put((String) values[index], values[index + 1]);
        }
        return row;
    }

    private static final class RecordingConnectionFactory implements JdbcConnectionFactory {
        private final List<Map<String, Object>> tableRows;
        private final Map<String, List<Map<String, Object>>> columnRowsByTable;
        private String jdbcUrl;
        private Properties properties;
        private String tableCatalog;
        private String tableSchemaPattern;

        private RecordingConnectionFactory(
                List<Map<String, Object>> tableRows,
                Map<String, List<Map<String, Object>>> columnRowsByTable
        ) {
            this.tableRows = tableRows;
            this.columnRowsByTable = columnRowsByTable;
        }

        @Override
        public Connection open(String jdbcUrl, Properties properties) {
            this.jdbcUrl = jdbcUrl;
            this.properties = properties;
            return proxy(Connection.class, (target, method, args) -> switch (method.getName()) {
                case "isValid" -> true;
                case "getMetaData" -> metadata();
                case "close" -> null;
                case "isClosed" -> false;
                default -> defaultValue(method.getReturnType());
            });
        }

        private DatabaseMetaData metadata() {
            return proxy(DatabaseMetaData.class, (target, method, args) -> {
                if ("getTables".equals(method.getName())) {
                    tableCatalog = (String) args[0];
                    tableSchemaPattern = (String) args[1];
                    return resultSet(tableRows);
                }
                if ("getColumns".equals(method.getName())) {
                    return resultSet(columnRowsByTable.getOrDefault((String) args[2], List.of()));
                }
                return defaultValue(method.getReturnType());
            });
        }
    }

    private static ResultSet resultSet(List<Map<String, Object>> rows) {
        return proxy(ResultSet.class, new InvocationHandler() {
            private int index = -1;

            @Override
            public Object invoke(Object target, java.lang.reflect.Method method, Object[] args) {
                return switch (method.getName()) {
                    case "next" -> ++index < rows.size();
                    case "getString" -> {
                        Object value = rows.get(index).get((String) args[0]);
                        yield value == null ? null : String.valueOf(value);
                    }
                    case "getInt" -> {
                        Object value = rows.get(index).get((String) args[0]);
                        yield value instanceof Number number ? number.intValue() : 0;
                    }
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                };
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    private static Object defaultValue(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        return null;
    }
}
