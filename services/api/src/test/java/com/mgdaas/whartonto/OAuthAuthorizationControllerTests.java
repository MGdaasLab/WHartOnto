package com.mgdaas.whartonto;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WHONTO-103 用户已授权应用管理:列表/撤销;撤销后该 client 令牌立即失效。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OAuthAuthorizationControllerTests {

    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID DEMO_CLIENT_ROW_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Cookie adminCookie;

    @BeforeEach
    void setUp() throws Exception {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin");
        adminCookie = TestAuth.adminSession(mockMvc);
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type LIKE 'OAUTH%'");
    }

    @Test
    void listsAuthorizationsGroupedByClient() throws Exception {
        seedAuthorization("list-1");
        seedAuthorization("list-2");
        jdbcTemplate.update("""
                INSERT INTO oauth_consent (registered_client_id, principal_name, authorities)
                VALUES (?, ?, 'SCOPE_profile')
                """, DEMO_CLIENT_ROW_ID, ADMIN_ID.toString());

        mockMvc.perform(get("/api/v1/me/oauth/authorizations").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].clientId").value("whartonto-mcp-demo"))
                .andExpect(jsonPath("$.data[0].clientName").value("WhartOnto MCP 演示客户端"))
                .andExpect(jsonPath("$.data[0].scopes[0]").value("profile"));
    }

    @Test
    void revokeDeletesAuthorizationsAndConsentForUserClientPair() throws Exception {
        seedAuthorization("revoke-1");
        jdbcTemplate.update("""
                INSERT INTO oauth_consent (registered_client_id, principal_name, authorities)
                VALUES (?, ?, 'SCOPE_profile')
                """, DEMO_CLIENT_ROW_ID, ADMIN_ID.toString());

        mockMvc.perform(delete("/api/v1/me/oauth/authorizations/whartonto-mcp-demo")
                        .cookie(adminCookie).with(csrf()))
                .andExpect(status().isOk());

        Integer authorizations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_authorization WHERE principal_name = ?",
                Integer.class, ADMIN_ID.toString());
        Integer consents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_consent WHERE principal_name = ?",
                Integer.class, ADMIN_ID.toString());
        org.assertj.core.api.Assertions.assertThat(authorizations).isZero();
        org.assertj.core.api.Assertions.assertThat(consents).isZero();
        Integer auditEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'OAUTH_AUTHORIZATION_REVOKED'",
                Integer.class);
        org.assertj.core.api.Assertions.assertThat(auditEvents).isGreaterThanOrEqualTo(1);
    }

    @Test
    void revokeUnknownClientReturnsNotFound() throws Exception {
        mockMvc.perform(delete("/api/v1/me/oauth/authorizations/no-such-client")
                        .cookie(adminCookie).with(csrf()))
                .andExpect(status().isNotFound());
    }

    private void seedAuthorization(String id) {
        jdbcTemplate.update("""
                        INSERT INTO oauth_authorization (id, registered_client_id, principal_name,
                            authorization_grant_type, authorized_scopes, state)
                        VALUES (?, ?, ?, 'authorization_code', 'profile mcp', ?)
                        """,
                id, DEMO_CLIENT_ROW_ID, ADMIN_ID.toString(), "state-" + id);
    }
}
