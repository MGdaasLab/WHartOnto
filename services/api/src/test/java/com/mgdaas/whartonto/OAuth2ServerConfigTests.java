package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内置授权服务器(WHONTO-103)发现端点与授权入口行为:
 * - RFC 8414 授权服务器元数据由本机提供(不再代理 Keycloak)
 * - RFC 9728 受保护资源元数据指向本机 issuer
 * - 未登录访问 /oauth2/authorize 跳转前端 consent 页(带原查询参数)
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class OAuth2ServerConfigTests {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void authorizationServerDiscoveryIsServedLocally() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/.well-known/oauth-authorization-server", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = response.getBody();
        assertThat(body).isNotNull();
        // test profile: issuer-uri 默认 http://localhost:8080
        assertThat(String.valueOf(body.get("issuer"))).isEqualTo("http://localhost:8080");
        assertThat(String.valueOf(body.get("authorization_endpoint"))).contains("/oauth2/authorize");
        assertThat(String.valueOf(body.get("token_endpoint"))).contains("/oauth2/token");
        assertThat(String.valueOf(body.get("revocation_endpoint"))).contains("/oauth2/revoke");
        assertThat(String.valueOf(body.get("jwks_uri"))).contains("/oauth2/jwks");
    }

    @Test
    @SuppressWarnings("unchecked")
    void protectedResourceMetadataPointsToBuiltinIssuer() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/.well-known/oauth-protected-resource", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("resource")).isEqualTo("http://localhost:8080/mcp");
        List<String> servers = (List<String>) body.get("authorization_servers");
        assertThat(servers).containsExactly("http://localhost:8080");
    }

    @Test
    void unauthenticatedAuthorizeRequestRedirectsToFrontendConsentPage() throws Exception {
        // 使用原生 HttpClient:TestRestTemplate 对已编码查询参数会二次编码
        String url = "http://127.0.0.1:" + port + "/oauth2/authorize"
                + "?response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=http%3A%2F%2Flocalhost%3A8765%2Fcallback&scope=profile&state=xyz"
                + "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256";
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(302);
        String location = response.headers().firstValue("Location").orElseThrow();
        assertThat(location)
                .doesNotContain("keycloak")
                .contains("/oauth/consent")
                .contains("client_id=whartonto-mcp-demo")
                .contains("state=xyz");
    }

    @Test
    void authorizeWithStaleSessionCookieClearsItAndStillRedirectsToConsent() throws Exception {
        // 撤销授权/API 重启后浏览器常带着失效的 WHARTONTO_SESSION 直连 authorize:
        // 必须 302 到前端 consent/登录页(并清 cookie),而不是 401 JSON 死胡同
        String url = "http://127.0.0.1:" + port + "/oauth2/authorize"
                + "?response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=http%3A%2F%2Flocalhost%3A8765%2Fcallback&scope=profile&state=stale"
                + "&code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM&code_challenge_method=S256";
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url))
                        .header("Cookie", "WHARTONTO_SESSION=stale-and-invalid-value")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode())
                .as("失效 cookie 应清掉并放行到 302,而不是 401 JSON")
                .isEqualTo(302);
        assertThat(response.headers().firstValue("Location").orElseThrow()).contains("/oauth/consent");
        assertThat(response.headers().allValues("Set-Cookie").toString())
                .contains("WHARTONTO_SESSION=;")
                .contains("Max-Age=0");
    }

    @Test
    void jwksEndpointExposesRsaKey() {
        ResponseEntity<Map> response = restTemplate.getForEntity("/oauth2/jwks", Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(String.valueOf(response.getBody())).contains("RSA");
    }
}
