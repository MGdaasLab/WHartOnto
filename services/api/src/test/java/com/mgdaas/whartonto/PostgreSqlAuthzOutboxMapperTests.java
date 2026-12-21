package com.mgdaas.whartonto;

import com.mgdaas.whartonto.authz.outbox.AuthzOutboxMapper;
import com.mgdaas.whartonto.common.mybatis.UuidTypeHandler;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PostgreSqlAuthzOutboxMapperTests {
    @Test
    void aggregateLockMapsCleanlyAndRemainsHeldUntilTransactionEnds() throws Exception {
        String url = System.getProperty("whartonto.test.postgresql.url");
        String username = System.getProperty("whartonto.test.postgresql.username", "whartonto");
        String password = System.getProperty("whartonto.test.postgresql.password", "");
        PostgreSQLContainer<?> postgres = null;
        if (url == null || url.isBlank()) {
            assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                    "Docker is required when whartonto.test.postgresql.url is not set");
            postgres = new PostgreSQLContainer<>("postgres:16-alpine");
            postgres.start();
            url = postgres.getJdbcUrl();
            username = postgres.getUsername();
            password = postgres.getPassword();
        }
        String aggregateType = "PROJECT_AUTHORIZATION";
        UUID aggregateId = UUID.randomUUID();

        try {
            DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
            Configuration configuration = new Configuration(new Environment(
                    "postgresql", new JdbcTransactionFactory(), dataSource));
            configuration.setDatabaseId("postgresql");
            configuration.getTypeHandlerRegistry().register(UUID.class, UuidTypeHandler.class);
            try (InputStream mapperXml = getClass().getClassLoader()
                    .getResourceAsStream("mapper/authz/AuthzOutboxMapper.xml")) {
                assertThat(mapperXml).isNotNull();
                new XMLMapperBuilder(mapperXml, configuration, "mapper/authz/AuthzOutboxMapper.xml",
                        configuration.getSqlFragments()).parse();
            }

            try (SqlSession lockSession = new SqlSessionFactoryBuilder().build(configuration).openSession(false);
                 Connection observer = DriverManager.getConnection(url, username, password)) {
                lockSession.getMapper(AuthzOutboxMapper.class).lockAggregate(aggregateType, aggregateId);

                observer.setAutoCommit(false);
                assertThat(tryLock(observer, aggregateType, aggregateId)).isFalse();
                observer.rollback();

                lockSession.getConnection().rollback();
                assertThat(tryLock(observer, aggregateType, aggregateId)).isTrue();
                observer.rollback();
            }
        } finally {
            if (postgres != null) {
                postgres.stop();
            }
        }
    }

    private boolean tryLock(Connection connection, String aggregateType, UUID aggregateId) throws Exception {
        try (var statement = connection.prepareStatement("""
                SELECT pg_try_advisory_xact_lock(
                    hashtextextended(? || ':' || CAST(? AS text), 0)
                )
                """)) {
            statement.setString(1, aggregateType);
            statement.setObject(2, aggregateId);
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getBoolean(1);
            }
        }
    }
}
