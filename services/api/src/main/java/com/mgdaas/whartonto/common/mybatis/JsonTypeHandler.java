package com.mgdaas.whartonto.common.mybatis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

/**
 * Type handler for JSON columns mapped as String.
 *
 * <p>Write path: PostgreSQL receives the text via {@code setObject(.., Types.OTHER)} so the server
 * parses it as JSON; other databases get a plain string bind.
 *
 * <p>Read path: PostgreSQL returns the stored JSON text verbatim (including the quotes of a string
 * scalar), so it must be returned unchanged. H2 in PostgreSQL mode returns JSON string scalars
 * double-encoded (a stored {@code "BUS"} comes back as the 9-char text {@code "\"BUS\""}), so the
 * outer encoding layer is unwrapped there only.
 */
public class JsonTypeHandler extends BaseTypeHandler<String> {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType) throws SQLException {
        if (isPostgreSql(ps.getConnection())) {
            ps.setObject(i, parameter, Types.OTHER);
            return;
        }
        ps.setString(i, parameter);
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return normalizeJsonResult(rs.getString(columnName), rs.getStatement().getConnection());
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return normalizeJsonResult(rs.getString(columnIndex), rs.getStatement().getConnection());
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return normalizeJsonResult(cs.getString(columnIndex), cs.getConnection());
    }

    private boolean isPostgreSql(Connection connection) throws SQLException {
        String databaseProductName = connection.getMetaData().getDatabaseProductName();
        return "PostgreSQL".equalsIgnoreCase(databaseProductName);
    }

    private String normalizeJsonResult(String value, Connection connection) throws SQLException {
        if (value == null || value.isBlank() || isPostgreSql(connection)) {
            return value;
        }
        try {
            JsonNode jsonNode = OBJECT_MAPPER.readTree(value);
            return jsonNode.isTextual() ? jsonNode.textValue() : value;
        } catch (JsonProcessingException exception) {
            return value;
        }
    }
}
