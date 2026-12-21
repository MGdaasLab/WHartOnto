package com.mgdaas.whartonto.common.mybatis;

import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.TypeHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@SpringBootTest
@ActiveProfiles("test")
class LocalDateTimeTypeHandlerTests {
    @Autowired
    private SqlSessionFactory sqlSessionFactory;

    @Test
    void localDateTimeHandlerMapsPostgreSqlTimestamptzValues() {
        TypeHandler<LocalDateTime> handler = sqlSessionFactory.getConfiguration()
                .getTypeHandlerRegistry()
                .getTypeHandler(LocalDateTime.class, JdbcType.TIMESTAMP_WITH_TIMEZONE);
        AtomicReference<LocalDateTime> actual = new AtomicReference<>();

        assertThat(handler).isNotNull();
        assertThatCode(() -> actual.set(handler.getResult(
                timestamptzResultSet(OffsetDateTime.parse("2026-07-02T12:30:45+08:00")),
                "created_at"
        ))).doesNotThrowAnyException();

        assertThat(actual.get()).isEqualTo(LocalDateTime.of(2026, 7, 2, 12, 30, 45));
    }

    private ResultSet timestamptzResultSet(OffsetDateTime value) {
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getObject" -> {
                        if (args.length == 2 && args[1] == LocalDateTime.class) {
                            throw new SQLException("Cannot convert the column of type TIMESTAMPTZ to requested type java.time.LocalDateTime.");
                        }
                        yield value;
                    }
                    case "wasNull" -> false;
                    case "toString" -> "PostgreSQL TIMESTAMPTZ result set";
                    default -> throw new UnsupportedOperationException(method.toString());
                }
        );
    }
}
