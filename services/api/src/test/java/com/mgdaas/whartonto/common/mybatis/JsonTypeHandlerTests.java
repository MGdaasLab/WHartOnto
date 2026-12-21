package com.mgdaas.whartonto.common.mybatis;

import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.Test;

import java.sql.CallableStatement;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JsonTypeHandlerTests {
    @Test
    void postgresJsonParametersUseOtherJdbcType() throws Exception {
        List<String> calls = new ArrayList<>();

        new JsonTypeHandler().setNonNullParameter(
                preparedStatement("PostgreSQL", calls),
                7,
                "{\"username\":\"admin\"}",
                JdbcType.OTHER
        );

        assertThat(calls).containsExactly("setObject:7:{\"username\":\"admin\"}:" + Types.OTHER);
    }

    @Test
    void nonPostgresJsonParametersUseStringJdbcType() throws Exception {
        List<String> calls = new ArrayList<>();

        new JsonTypeHandler().setNonNullParameter(
                preparedStatement("H2", calls),
                3,
                "{}",
                JdbcType.VARCHAR
        );

        assertThat(calls).containsExactly("setString:3:{}");
    }

    @Test
    void unwrapsQuotedJsonObjectStringsFromH2ResultSets() throws Exception {
        String value = new JsonTypeHandler().getNullableResult(
                resultSet("H2", "\"{\\\"type\\\":\\\"POSTGRES_TABLE\\\"}\""), "payload_json");
        assertThat(value).isEqualTo("{\"type\":\"POSTGRES_TABLE\"}");
    }

    @Test
    void unwrapsDoubleEncodedJsonScalarsFromH2ResultSets() throws Exception {
        // H2 (PostgreSQL mode) returns JSON scalars double-encoded: "\"BUS\"" (9 chars raw)
        String value = new JsonTypeHandler().getNullableResult(resultSet("H2", "\"\\\"BUS\\\"\""), "value_json");
        assertThat(value).isEqualTo("\"BUS\"");
    }

    @Test
    void leavesJsonObjectStringsUnchangedFromH2ResultSets() throws Exception {
        String value = new JsonTypeHandler().getNullableResult(
                resultSet("H2", "{\"type\":\"POSTGRES_TABLE\"}"), "payload_json");
        assertThat(value).isEqualTo("{\"type\":\"POSTGRES_TABLE\"}");
    }

    @Test
    void postgresJsonScalarsAreNotUnwrapped() throws Exception {
        // PostgreSQL JDBC returns a JSON scalar with its quotes intact: "\"BUS\"" means the 5-char string "BUS"
        String value = new JsonTypeHandler().getNullableResult(resultSet("PostgreSQL", "\"BUS\""), "value_json");
        assertThat(value).isEqualTo("\"BUS\"");
    }

    @Test
    void postgresDoubleEncodedObjectStringsStayUnchanged() throws Exception {
        // PostgreSQL parses JSON on write (Types.OTHER), so a JSON string scalar holding an
        // object text is intentional data and must round-trip byte-for-byte
        String value = new JsonTypeHandler().getNullableResult(
                resultSet("PostgreSQL", "\"{\\\"type\\\":\\\"POSTGRES_TABLE\\\"}\""), "payload_json");
        assertThat(value).isEqualTo("\"{\\\"type\\\":\\\"POSTGRES_TABLE\\\"}\"");
    }

    @Test
    void h2DoubleEncodedObjectStringsStillUnwrap() throws Exception {
        // regression guard for the original pipeline fix (H2-only double encoding)
        String value = new JsonTypeHandler().getNullableResult(
                resultSet("H2", "\"{\\\"type\\\":\\\"POSTGRES_TABLE\\\"}\""), "payload_json");
        assertThat(value).isEqualTo("{\"type\":\"POSTGRES_TABLE\"}");
    }

    @Test
    void unwrapsQuotedJsonObjectStringsFromH2CallableStatements() throws Exception {
        String value = new JsonTypeHandler().getNullableResult(callableStatement("H2", "\"{}\""), 1);
        assertThat(value).isEqualTo("{}");
    }

    private PreparedStatement preparedStatement(String databaseProductName, List<String> calls) {
        Connection connection = connection(databaseProductName);
        return (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConnection" -> connection;
                    case "setObject" -> {
                        calls.add("setObject:" + args[0] + ":" + args[1] + ":" + args[2]);
                        yield null;
                    }
                    case "setString" -> {
                        calls.add("setString:" + args[0] + ":" + args[1]);
                        yield null;
                    }
                    case "toString" -> "JSON prepared statement";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }

    private ResultSet resultSet(String databaseProductName, String value) {
        Connection connection = connection(databaseProductName);
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getString" -> value;
                    case "getStatement" -> statement(connection);
                    case "toString" -> databaseProductName + " JSON result set";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }

    private Statement statement(Connection connection) {
        return (Statement) Proxy.newProxyInstance(
                Statement.class.getClassLoader(),
                new Class<?>[]{Statement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConnection" -> connection;
                    case "toString" -> "JSON statement";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }

    private CallableStatement callableStatement(String databaseProductName, String value) {
        Connection connection = connection(databaseProductName);
        return (CallableStatement) Proxy.newProxyInstance(
                CallableStatement.class.getClassLoader(),
                new Class<?>[]{CallableStatement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getString" -> value;
                    case "getConnection" -> connection;
                    case "toString" -> databaseProductName + " JSON callable statement";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }

    private Connection connection(String databaseProductName) {
        DatabaseMetaData metaData = (DatabaseMetaData) Proxy.newProxyInstance(
                DatabaseMetaData.class.getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDatabaseProductName" -> databaseProductName;
                    case "toString" -> databaseProductName + " metadata";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> metaData;
                    case "toString" -> databaseProductName + " connection";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }
}
