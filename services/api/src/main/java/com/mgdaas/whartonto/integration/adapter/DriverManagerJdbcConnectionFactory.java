package com.mgdaas.whartonto.integration.adapter;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

class DriverManagerJdbcConnectionFactory implements JdbcConnectionFactory {
    @Override
    public Connection open(String jdbcUrl, Properties properties) throws SQLException {
        return DriverManager.getConnection(jdbcUrl, properties);
    }
}
