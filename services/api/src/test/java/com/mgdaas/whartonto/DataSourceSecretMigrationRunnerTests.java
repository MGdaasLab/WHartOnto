package com.mgdaas.whartonto;

import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import com.mgdaas.whartonto.integration.service.DataSourceSecretMigrationRunner;
import com.mgdaas.whartonto.integration.service.DataSourceSecretService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DataSourceSecretMigrationRunnerTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private DataSourceSecretMigrationRunner runner;
    @Autowired
    private DataSourceSecretService secretService;
    @Autowired
    private IntegrationMapper integrationMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanSources() {
        jdbcTemplate.update("DELETE FROM data_source_secret WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE project_id = ?", PROJECT_ID);
    }

    @Test
    void migratesHistoricalPlaintextAndIsIdempotent() {
        DataSource source = insertSource(
                "legacy_secret_source",
                "{\"host\":\"db\",\"password\":\"legacy-secret\"}",
                1
        );

        runner.migratePlaintextSecrets();
        runner.migratePlaintextSecrets();

        Map<String, Object> stored = jdbcTemplate.queryForMap(
                "SELECT CAST(config_json AS VARCHAR) config_json, config_version FROM data_source WHERE id = ?",
                source.getId()
        );
        assertThat(stored.get("config_json").toString()).isEqualTo("{\"host\":\"db\"}");
        assertThat(((Number) stored.get("config_version")).intValue()).isEqualTo(2);
        assertThat(secretService.decryptSecrets(PROJECT_ID, source.getId()))
                .containsExactly(Map.entry("password", "legacy-secret"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_source_secret WHERE data_source_id = ?",
                Integer.class,
                source.getId()
        )).isEqualTo(1);
    }

    @Test
    void leavesAlreadySanitizedSourcesUnchanged() {
        DataSource source = insertSource("sanitized_source", "{\"host\":\"db\"}", 2);

        runner.migratePlaintextSecrets();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM data_source_secret WHERE data_source_id = ?",
                Integer.class,
                source.getId()
        )).isZero();
    }

    private DataSource insertSource(String code, String configJson, int configVersion) {
        LocalDateTime now = LocalDateTime.now();
        DataSource source = new DataSource(
                UUID.randomUUID(), PROJECT_ID, "Migration Source", code,
                DataSourceType.POSTGRES, configJson, "{}", configVersion,
                "ACTIVE", ADMIN_USER_ID, now, now
        );
        integrationMapper.insertDataSource(source);
        return source;
    }
}
