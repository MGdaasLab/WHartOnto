package com.mgdaas.whartonto.runtime.mapper;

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

/** Preserves JSON scalar syntax when a stored value is read back for materialization. */
public class RawJsonTypeHandler extends BaseTypeHandler<String> {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Override
    public void setNonNullParameter(PreparedStatement ps, int index, String parameter, JdbcType jdbcType)
            throws SQLException {
        ps.setString(index, parameter);
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return normalize(rs.getString(columnName), rs.getStatement().getConnection());
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return normalize(rs.getString(columnIndex), rs.getStatement().getConnection());
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return normalize(cs.getString(columnIndex), cs.getConnection());
    }

    private String normalize(String value, Connection connection) throws SQLException {
        if (value == null || value.isBlank()
                || !"H2".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName())) {
            return value;
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(value);
            return node.isTextual() ? node.textValue() : value;
        } catch (JsonProcessingException exception) {
            return value;
        }
    }
}
