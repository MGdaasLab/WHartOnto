package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceType;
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
class DataSourceSecretServiceTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private DataSourceSecretService service;
    @Autowired
    private IntegrationMapper integrationMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private ObjectMapper objectMapper;

    private DataSource source;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM data_source_secret WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE project_id = ?", PROJECT_ID);
        LocalDateTime now = LocalDateTime.now();
        source = new DataSource(
                UUID.randomUUID(), PROJECT_ID, "Secret Service Source", "secret_service_" + UUID.randomUUID(),
                DataSourceType.POSTGRES,
                "{\"host\":\"db\",\"username\":\"app\"}", "{}", 2, "ACTIVE",
                ADMIN_USER_ID, now, now
        );
        integrationMapper.insertDataSource(source);
    }

    @Test
    void replacesAndDecryptsSecretsWithoutStoringPlaintext() {
        service.replaceSecrets(PROJECT_ID, source.getId(), Map.of("password", "top-secret"));

        String stored = jdbcTemplate.queryForObject(
                "SELECT secret_ref FROM data_source_secret WHERE data_source_id = ? AND secret_key = 'password'",
                String.class,
                source.getId()
        );
        assertThat(stored).doesNotContain("top-secret");
        assertThat(service.decryptSecrets(PROJECT_ID, source.getId()))
                .containsExactly(Map.entry("password", "top-secret"));
    }

    @Test
    void replacementDeletesSecretsMissingFromNewConfiguration() {
        service.replaceSecrets(PROJECT_ID, source.getId(), Map.of("password", "one", "authValue", "two"));
        service.replaceSecrets(PROJECT_ID, source.getId(), Map.of("password", "three"));

        assertThat(service.decryptSecrets(PROJECT_ID, source.getId()))
                .containsExactly(Map.entry("password", "three"));
    }

    @Test
    void reconstructsRuntimeConfigFromSanitizedJsonAndSecrets() throws Exception {
        service.replaceSecrets(PROJECT_ID, source.getId(), Map.of("password", "top-secret"));

        JsonNode runtimeConfig = objectMapper.readTree(service.reconstructConfig(source));

        assertThat(runtimeConfig.path("host").asText()).isEqualTo("db");
        assertThat(runtimeConfig.path("username").asText()).isEqualTo("app");
        assertThat(runtimeConfig.path("password").asText()).isEqualTo("top-secret");
    }
}
