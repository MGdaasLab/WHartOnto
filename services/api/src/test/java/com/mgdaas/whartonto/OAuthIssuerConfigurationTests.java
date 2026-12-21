package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * issuer 可配置化(WHONTO-103 部署适配,QA 形态):
 * - whartonto.oauth.issuer-uri 配置项决定 discovery 元数据、JWT iss 与受保护资源元数据;
 * - ingress + web nginx 两层 HTTP 反代后,请求携带 X-Forwarded-Proto/Host,
 *   server.forward-headers-strategy=framework 将请求还原为外部 https 地址,
 *   授权端点与令牌端点在反代链路上正常工作。
 * 注:SAS 1.3.x 的 endpoints matcher 仅按 issuer 的 path 部分匹配(issuer 无 path 时
 * 不校验 scheme/host),X-Forwarded 还原服务于请求内构造的绝对地址与端点可达性;
 * 版本升级若改为绝对地址匹配,本链路依旧成立。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "whartonto.oauth.issuer-uri=https://whartonto.example.com",
                "whartonto.oauth.web-base-uri=https://whartonto.example.com",
                "server.port=0"
        })
@ActiveProfiles("test")
class OAuthIssuerConfigurationTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ISSUER = "https://whartonto.example.com";
    private static final String CLIENT_ID = "whoc-issuer-test";
    private static final String CLIENT_SECRET = "issuer-secret-1";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CLIENT_ID);
        String bcryptHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode(CLIENT_SECRET);
        jdbcTemplate.update("""
                        INSERT INTO oauth_client (id, client_id, client_secret_hash, client_name, redirect_uris,
                            scopes, grant_types, require_proof_key, require_consent, status)
                        VALUES (?, ?, ?, ?, '', ?, ?, FALSE, FALSE, 'ENABLED')
                        """,
                UUID.randomUUID(), CLIENT_ID, bcryptHash, "issuer 配置测试客户端",
                "object:read", "client_credentials");
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CLIENT_ID);
    }

    @Test
    void discoveryMetadataReflectsConfiguredIssuer() throws Exception {
        HttpResponse<String> response = send("/.well-known/oauth-authorization-server", true);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.path("issuer").asText()).isEqualTo(ISSUER);
        assertThat(body.path("authorization_endpoint").asText())
                .isEqualTo(ISSUER + "/oauth2/authorize");
        assertThat(body.path("token_endpoint").asText())
                .isEqualTo(ISSUER + "/oauth2/token");
    }

    @Test
    void protectedResourceMetadataPointsToConfiguredIssuer() throws Exception {
        HttpResponse<String> response = send("/.well-known/oauth-protected-resource", true);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode body = MAPPER.readTree(response.body());
        assertThat(body.path("authorization_servers").get(0).asText()).isEqualTo(ISSUER);
    }

    @Test
    void authorizeEndpointWorksViaForwardedHttpsRequest() throws Exception {
        // 模拟 ingress + web nginx 反代:HTTP 直达本机,但携带 X-Forwarded 头。
        // 未登录预期 302 到前端 consent 页(授权链可达,而非 4xx 死胡同)。
        HttpResponse<String> response = send("/oauth2/authorize"
                + "?response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=http%3A%2F%2Flocalhost%3A8765%2Fcallback&scope=profile&state=fwd"
                + "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256",
                true);

        assertThat(response.statusCode())
                .as("反代形态下授权端点应 302 consent,实际 status=%s body=%s",
                        response.statusCode(), response.body())
                .isEqualTo(302);
        assertThat(response.headers().firstValue("Location").orElseThrow()).contains("/oauth/consent");
    }

    @Test
    void clientCredentialsTokenCarriesConfiguredIssuer() throws Exception {
        // 端到端:反代形态下请求令牌端点,签发的 JWT iss 必须等于配置的 issuer。
        String basic = Base64.getEncoder().encodeToString(
                (CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/oauth2/token"))
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "whartonto.example.com")
                .header("Authorization", "Basic " + basic)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials&scope=object:read"))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode())
                .as("token 响应: %s", response.body())
                .isEqualTo(200);
        JsonNode token = MAPPER.readTree(response.body());
        assertThat(token.hasNonNull("access_token")).isTrue();

        String[] parts = token.path("access_token").asText().split("\\.");
        assertThat(parts).hasSize(3);
        JsonNode claims = MAPPER.readTree(new String(Base64.getUrlDecoder().decode(parts[1]),
                StandardCharsets.UTF_8));
        assertThat(claims.path("iss").asText()).isEqualTo(ISSUER);
        assertThat(claims.path("client_id").asText()).isEqualTo(CLIENT_ID);
    }

    /** forwarded=true 时携带反代头(模拟经 web nginx 的请求)。 */
    private HttpResponse<String> send(String pathAndQuery, boolean forwarded) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + pathAndQuery)).GET();
        if (forwarded) {
            builder.header("X-Forwarded-Proto", "https")
                    .header("X-Forwarded-Host", "whartonto.example.com");
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
