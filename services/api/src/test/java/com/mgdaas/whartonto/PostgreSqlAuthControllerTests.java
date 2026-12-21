package com.mgdaas.whartonto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlAuthControllerTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID MEMBER_ID = UUID.fromString("11000000-0000-0000-0000-000000000001");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("whartonto")
            .withUsername("whartonto")
            .withPassword("whartonto_dev");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("whartonto.auth.session.store", () -> "memory");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedData() {
        jdbcTemplate.update("DELETE FROM audit_event");
        jdbcTemplate.update("DELETE FROM project_member");
        jdbcTemplate.update("DELETE FROM project");
        jdbcTemplate.update("DELETE FROM user_account");

        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status) VALUES (?, ?, ?, ?, ?)",
                ADMIN_ID, "admin", "平台管理员", "admin@whartonto.local", "ACTIVE"
        );
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin");
        jdbcTemplate.update(
                "INSERT INTO project (id, code, name, description, status, created_by) VALUES (?, ?, ?, ?, ?, ?)",
                PROJECT_ID, "general-ops", "通用经营项目", "通用经营对象样例。", "ACTIVE", ADMIN_ID
        );
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, ?)",
                MEMBER_ID, PROJECT_ID, ADMIN_ID, "PROJECT_ADMIN"
        );
    }

    @Test
    void loginMapsPostgreSqlTimestamptzColumns() throws Exception {
        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("admin"))
                .andExpect(jsonPath("$.data.projects[0].code").value("general-ops"));
    }
}
