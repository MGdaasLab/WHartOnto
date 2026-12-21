package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.Base64Utils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-103 客户端凭证模式(confidential client,服务对服务集成):
 * Basic 认证 -> JWT access token(sub=client_id,无 security_version);
 * 错误 secret -> 401 invalid_client;禁用 client -> 拒绝。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.port=18099", "whartonto.oauth.issuer-uri=http://127.0.0.1:18099"})
@ActiveProfiles("test")
class OAuth2ClientCredentialsFlowTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CLIENT_ID = "whoc-test-cc";
    private static final String CLIENT_SECRET = "cc-secret-1";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private String baseUrl;

    @BeforeEach
    void setUp() {
        baseUrl = "http://127.0.0.1:18099";
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CLIENT_ID);
        String bcryptHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode(CLIENT_SECRET);
        jdbcTemplate.update("""
                        INSERT INTO oauth_client (id, client_id, client_secret_hash, client_name, redirect_uris,
                            scopes, grant_types, require_proof_key, require_consent, status)
                        VALUES (?, ?, ?, ?, '', ?, ?, FALSE, FALSE, 'ENABLED')
                        """,
                UUID.randomUUID(), CLIENT_ID, bcryptHash, "服务集成客户端",
                "object:read", "client_credentials");
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CLIENT_ID);
    }

    @Test
    void clientCredentialsIssuesJwtWithoutUserContext() throws Exception {
        JsonNode token = expectOk(requestToken(CLIENT_SECRET));
        assertThat(token.has("access_token")).isTrue();
        assertThat(token.has("refresh_token")).isFalse();
        assertThat(token.path("token_type").asText()).isEqualTo("Bearer");

        JsonNode claims = decodeJwt(token.path("access_token").asText());
        assertThat(claims.path("sub").asText()).isEqualTo(CLIENT_ID);
        assertThat(claims.has("security_version")).isFalse();
        assertThat(claims.path("client_id").asText()).isEqualTo(CLIENT_ID);
        assertThat(claims.path("scope").toString()).contains("object:read");
    }

    @Test
    void wrongSecretIsRejected() {
        ResponseEntity<Map> response = requestToken("wrong-secret");
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(String.valueOf(response.getBody())).contains("invalid_client");
    }

    @Test
    void disabledClientIsRejected() {
        jdbcTemplate.update("UPDATE oauth_client SET status = 'DISABLED' WHERE client_id = ?", CLIENT_ID);
        ResponseEntity<Map> response = requestToken(CLIENT_SECRET);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    // ---------- helpers ----------

    private ResponseEntity<Map> requestToken(String secret) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("scope", "object:read");
        return postToken(form, basicAuth(CLIENT_ID, secret));
    }

    private ResponseEntity<Map> postToken(MultiValueMap<String, String> form, String basicAuth) {
        StringBuilder body = new StringBuilder();
        form.forEach((name, values) -> values.forEach(value -> {
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(java.net.URLEncoder.encode(name, StandardCharsets.UTF_8))
                    .append('=')
                    .append(java.net.URLEncoder.encode(value, StandardCharsets.UTF_8));
        }));
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/oauth2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Authorization", basicAuth)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            Map<?, ?> parsed = response.statusCode() >= 400 && (response.body() == null || response.body().isBlank())
                    ? Map.of() : MAPPER.readValue(response.body(), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> result = (Map<String, Object>) parsed;
            return ResponseEntity.status(response.statusCode()).body(result);
        } catch (Exception exception) {
            throw new IllegalStateException("token request failed", exception);
        }
    }

    private JsonNode expectOk(ResponseEntity<Map> response) {
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return MAPPER.convertValue(response.getBody(), JsonNode.class);
    }

    private static String basicAuth(String username, String password) {
        return "Basic " + Base64Utils.encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static JsonNode decodeJwt(String token) throws Exception {
        String[] parts = token.split("\\.");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        return MAPPER.readTree(payload);
    }
}
