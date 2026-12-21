package com.mgdaas.whartonto.integration.adapter;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

@FunctionalInterface
interface JdbcConnectionFactory {
    Connection open(String jdbcUrl, Properties properties) throws SQLException;
}
