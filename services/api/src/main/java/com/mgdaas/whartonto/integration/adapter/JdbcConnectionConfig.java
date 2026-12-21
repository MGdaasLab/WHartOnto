package com.mgdaas.whartonto.integration.adapter;

record JdbcConnectionConfig(
        String host,
        Integer port,
        String database,
        String schema,
        String username,
        String password,
        String sslMode
) {
}
