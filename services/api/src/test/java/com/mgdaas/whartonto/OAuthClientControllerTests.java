package com.mgdaas.whartonto;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WHONTO-103 OAuth 客户端管理 API:SYSTEM_ADMIN 专属;
 * secret 仅创建/轮换响应明文一次,库中 BCrypt;禁用联动清空授权与同意。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OAuthClientControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Cookie adminCookie;
    private Cookie analystCookie;

    @BeforeEach
    void setUp() throws Exception {
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id LIKE 'whoc-t-%'");
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "analyst");
        adminCookie = TestAuth.adminSession(mockMvc);
        analystCookie = TestAuth.session(mockMvc, "analyst", "analyst");
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id LIKE 'whoc-t-%'");
    }

    @Test
    void adminCreatesConfidentialClientAndSecretShownOnlyOnce() throws Exception {
        String body = """
                {
                  "clientName": "测试应用",
                  "confidential": true,
                  "redirectUris": ["http://localhost:9000/cb"],
                  "scopes": ["profile", "mcp"],
                  "grantTypes": ["authorization_code", "refresh_token"],
                  "requireProofKey": true,
                  "requireConsent": true,
                  "accessTokenTtlSeconds": 1800,
                  "refreshTokenTtlSeconds": 86400
                }
                """;
        String response = mockMvc.perform(post("/api/v1/system/oauth-clients")
                        .cookie(adminCookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientName").value("测试应用"))
                .andExpect(jsonPath("$.data.clientId").isNotEmpty())
                .andExpect(jsonPath("$.data.clientSecret").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String clientId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
                .readTree(response).at("/data/clientId").asText();

        // 明文 secret 不再出现在列表,库中仅 BCrypt 哈希
        String listBody = mockMvc.perform(get("/api/v1/system/oauth-clients").cookie(adminCookie))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(listBody).contains(clientId);
        assertThat(listBody).doesNotContain("clientSecret");
        String hash = jdbcTemplate.queryForObject(
                "SELECT client_secret_hash FROM oauth_client WHERE client_id = ?", String.class, clientId);
        assertThat(hash).startsWith("$2");
        assertThat(hash).doesNotContain("secret");
    }

    @Test
    void nonAdminIsForbidden() throws Exception {
        mockMvc.perform(get("/api/v1/system/oauth-clients").cookie(analystCookie))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidScopeIsRejected() throws Exception {
        String body = """
                {"clientName":"x","confidential":false,
                 "redirectUris":["http://localhost:1/cb"],"scopes":["not-a-scope"],
                 "grantTypes":["authorization_code"],"requireProofKey":true,"requireConsent":true,
                 "accessTokenTtlSeconds":3600,"refreshTokenTtlSeconds":86400}
                """;
        mockMvc.perform(post("/api/v1/system/oauth-clients")
                        .cookie(adminCookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateEditClientFields() throws Exception {
        UUID id = insertClient("whoc-t-edit");
        String body = """
                {"clientName":"改名应用","confidential":false,
                 "redirectUris":["http://localhost:9001/cb"],"scopes":["profile"],
                 "grantTypes":["authorization_code"],"requireProofKey":true,"requireConsent":false,
                 "accessTokenTtlSeconds":600,"refreshTokenTtlSeconds":3600}
                """;
        mockMvc.perform(patch("/api/v1/system/oauth-clients/" + id)
                        .cookie(adminCookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientName").value("改名应用"))
                .andExpect(jsonPath("$.data.requireConsent").value(false));
    }

    @Test
    void rotateSecretInvalidatesOldOne() throws Exception {
        UUID id = insertClient("whoc-t-rotate");
        String first = mockMvc.perform(post("/api/v1/system/oauth-clients/{id}/secret", id)
                        .cookie(adminCookie).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientSecret").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String oldSecret = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
                .readTree(first).at("/data/clientSecret").asText();

        String second = mockMvc.perform(post("/api/v1/system/oauth-clients/{id}/secret", id)
                        .cookie(adminCookie).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String newSecret = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
                .readTree(second).at("/data/clientSecret").asText();

        assertThat(newSecret).isNotEqualTo(oldSecret);
        String hash = jdbcTemplate.queryForObject(
                "SELECT client_secret_hash FROM oauth_client WHERE id = ?", String.class, id);
        assertThat(new BCryptPasswordEncoder().matches(newSecret, hash)).isTrue();
        assertThat(new BCryptPasswordEncoder().matches(oldSecret, hash)).isFalse();
    }

    @Test
    void disableClientClearsAuthorizationsAndConsents() throws Exception {
        UUID id = insertClient("whoc-t-disable");
        UUID principal = UUID.fromString("00000000-0000-0000-0000-000000000001");
        jdbcTemplate.update("INSERT INTO oauth_consent (registered_client_id, principal_name, authorities) VALUES (?, ?, 'SCOPE_profile')",
                id, principal.toString());
        jdbcTemplate.update("""
                        INSERT INTO oauth_authorization (id, registered_client_id, principal_name, authorization_grant_type)
                        VALUES ('disable-test', ?, ?, 'authorization_code')
                        """, id, principal.toString());

        mockMvc.perform(post("/api/v1/system/oauth-clients/{id}/status", id)
                        .cookie(adminCookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());

        Integer authorizations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_authorization WHERE registered_client_id = ?", Integer.class, id);
        Integer consents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_consent WHERE registered_client_id = ?", Integer.class, id);
        assertThat(authorizations).isZero();
        assertThat(consents).isZero();
    }

    private UUID insertClient(String clientId) {
        UUID id = UUID.randomUUID();
        String hash = clientId.endsWith("rotate") || clientId.endsWith("edit")
                ? new BCryptPasswordEncoder().encode("init-secret")
                : null;
        jdbcTemplate.update("""
                        INSERT INTO oauth_client (id, client_id, client_secret_hash, client_name, redirect_uris,
                            scopes, grant_types, require_proof_key, require_consent, status)
                        VALUES (?, ?, ?, ?, 'http://localhost:9000/cb', 'profile mcp',
                            'authorization_code,refresh_token', TRUE, TRUE, 'ENABLED')
                        """,
                id, clientId, hash, "测试客户端");
        return id;
    }
}
