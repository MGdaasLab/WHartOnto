package com.mgdaas.whartonto;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-103 契约测试:V55 迁移在真实 PostgreSQL 上可用,
 * 且内置授权服务器授权码 + PKCE 全流程在 PostgreSQL 之上端到端打通。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.port=18098", "whartonto.oauth.issuer-uri=http://127.0.0.1:18098"})
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlOAuthServerTests {

    private static final String REDIRECT_URI = "http://localhost:8765/callback";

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
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("whartonto.auth.session.store", () -> "memory");
    }

    @org.springframework.boot.test.web.server.LocalServerPort
    private int port = 18098;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestRestTemplate testRestTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void flywayMigrationsApplyAndSeedOauthTables() throws Exception {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        Integer clientRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_client WHERE client_id = 'whartonto-mcp-demo'", Integer.class);
        assertThat(clientRows).isEqualTo(1);
        // V58 退役该菜单条目：入口改由控制台「系统管理」组按权限渲染
        Integer menuRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_menu_item WHERE item_key = 'oauth-clients'", Integer.class);
        assertThat(menuRows).isZero();
    }

    @Test
    void authorizationCodeWithPkceEndsInJwtOnPostgreSql() throws Exception {
        String baseUrl = "http://127.0.0.1:" + port;
        // 种子 admin 密码(Flyway 后手动置为可登录)
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin");

        String codeVerifier = OAuthTestSupport.base64Url(
                ("verifier-" + UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII));
        String codeChallenge = OAuthTestSupport.base64Url(MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII)));
        String state = "st-" + UUID.randomUUID();
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=profile%20mcp&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";

        jakarta.servlet.http.Cookie session = OAuthTestSupport.login(httpClient, baseUrl);
        HttpResponse<String> first = OAuthTestSupport.httpGet(httpClient,
                baseUrl + "/oauth2/authorize?" + query, session);
        assertThat(first.statusCode()).isEqualTo(302);

        HttpHeaders consentHeaders = OAuthTestSupport.consentHeaders(httpClient, baseUrl, session);
        org.springframework.web.client.RestTemplate lenient = OAuthTestSupport.lenientRestTemplate();
        ResponseEntity<Map> decide = lenient.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>("{\"clientId\":\"whartonto-mcp-demo\",\"approve\":true,\"query\":"
                        + com.fasterxml.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(query)
                        + "}", consentHeaders), Map.class);
        assertThat(decide.getStatusCode().value()).isEqualTo(200);

        HttpResponse<String> second = OAuthTestSupport.httpGet(httpClient,
                baseUrl + "/oauth2/authorize?" + query, session);
        assertThat(second.statusCode()).isEqualTo(302);
        String callback = second.headers().firstValue("Location").orElseThrow();
        assertThat(callback).startsWith(REDIRECT_URI + "?code=");
        String code = OAuthTestSupport.extractParam(callback, "code");

        StringBuilder form = new StringBuilder("grant_type=authorization_code")
                .append("&code=").append(code)
                .append("&redirect_uri=").append(java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8))
                .append("&client_id=whartonto-mcp-demo")
                .append("&code_verifier=").append(codeVerifier);
        HttpResponse<String> token = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/oauth2/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(token.statusCode()).isEqualTo(200);
        assertThat(token.body()).contains("access_token");

        // RFC 8414 元数据
        ResponseEntity<Map> discovery = testRestTemplate.getForEntity(
                URI.create(baseUrl + "/.well-known/oauth-authorization-server"), Map.class);
        assertThat(discovery.getStatusCode().value()).isEqualTo(200);

        // 清理授权状态,避免影响其他用例
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
    }
}
