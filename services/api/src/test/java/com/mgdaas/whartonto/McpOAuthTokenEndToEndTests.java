package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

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
 * WHONTO-103:MCP 端点双凭证 —— OAuth access token(授权码流程签发,sub=用户)。
 * 同一 token 同时被 security_version 吊销机制覆盖:bump 后立即失效。
 * 注:client_credentials token 的 sub=client_id,不是平台用户,不用于 /mcp。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.port=18099", "whartonto.oauth.issuer-uri=http://127.0.0.1:18099"})
@ActiveProfiles("test")
class McpOAuthTokenEndToEndTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REDIRECT_URI = "http://localhost:8765/callback";
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private org.springframework.boot.test.web.client.TestRestTemplate testRestTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final RestTemplate restTemplate = OAuthTestSupport.lenientRestTemplate();
    private String baseUrl;
    private String codeVerifier;

    @BeforeEach
    void setUp() throws Exception {
        baseUrl = "http://127.0.0.1:18099";
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type LIKE 'OAUTH%'");
        codeVerifier = OAuthTestSupport.base64Url(
                ("verifier-" + UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII));
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin");
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type LIKE 'OAUTH%'");
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void oauthAccessTokenAuthenticatesMcpEndpointAndRevokesOnSecurityVersionBump() throws Exception {
        String accessToken = obtainUserAccessTokenViaAuthorizationCode();
        assertThat(accessToken).isNotBlank();

        // 1) OAuth token 调 /mcp initialize + tools/list 成功
        HttpResponse<String> init = mcpPost(initializeRequest(), accessToken, null);
        assertThat(init.statusCode()).isEqualTo(200);
        String sessionId = init.headers().firstValue("mcp-session-id").orElse(null);
        assertThat(sessionId).isNotBlank();

        HttpResponse<String> tools = mcpPost(toolsListRequest(), accessToken, sessionId);
        assertThat(tools.statusCode()).isEqualTo(200);

        // 2) bump security_version(模拟管理员吊销该用户全部凭证)后同一 token 失效
        jdbcTemplate.update(
                "UPDATE user_account SET security_version = security_version + 1 WHERE username = 'admin'");
        HttpResponse<String> afterRevoke = mcpPost(toolsListRequest(), accessToken, sessionId);
        assertThat(afterRevoke.statusCode()).isEqualTo(401);
        assertThat(afterRevoke.headers().firstValue(HttpHeaders.WWW_AUTHENTICATE).orElse(""))
                .contains("resource_metadata");
    }

    @Test
    void revokingTheAuthorizationInvalidatesTheIssuedTokenImmediately() throws Exception {
        String accessToken = obtainUserAccessTokenViaAuthorizationCode();
        HttpResponse<String> init = mcpPost(initializeRequest(), accessToken, null);
        assertThat(init.statusCode()).isEqualTo(200);

        // 用户在「已授权应用」撤销:删除该 (user, client) 的授权与同意记录
        jdbcTemplate.update("""
                        DELETE FROM oauth_authorization WHERE principal_name = (
                            SELECT CAST(id AS VARCHAR) FROM user_account WHERE username = 'admin')
                          AND registered_client_id = '60000000-0000-0000-0000-000000000001'
                        """);
        jdbcTemplate.update("""
                        DELETE FROM oauth_consent WHERE principal_name = (
                            SELECT CAST(id AS VARCHAR) FROM user_account WHERE username = 'admin')
                          AND registered_client_id = '60000000-0000-0000-0000-000000000001'
                        """);

        // 同一 token 立即失效(授权记录回查),无需等 JWT 自然过期
        HttpResponse<String> after = mcpPost(toolsListRequest(), accessToken, null);
        assertThat(after.statusCode()).isEqualTo(401);
        assertThat(after.headers().firstValue(HttpHeaders.WWW_AUTHENTICATE).orElse(""))
                .contains("resource_metadata");
    }

    @Test
    void tokenScopesGateIndividualTools() throws Exception {
        // 只授予 mcp + ontology:read:本体读取工具可用,项目读取被 scope 拒绝
        String accessToken = obtainUserAccessTokenViaAuthorizationCode("mcp ontology:read");

        HttpResponse<String> init = mcpPost(initializeRequest(), accessToken, null);
        assertThat(init.statusCode()).isEqualTo(200);
        String sessionId = init.headers().firstValue("mcp-session-id").orElse(null);

        String listObjectTypes = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"ontology.list_object_types\","
                + "\"arguments\":{\"projectId\":\"" + PROJECT_ID + "\"}}}";
        HttpResponse<String> allowed = mcpPost(listObjectTypes, accessToken, sessionId);
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.body()).doesNotContain("OAUTH_SCOPE_REQUIRED");

        String listProjects = "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"project.list\",\"arguments\":{}}}";
        HttpResponse<String> denied = mcpPost(listProjects, accessToken, sessionId);
        assertThat(denied.statusCode()).isEqualTo(200); // JSON-RPC 层成功,工具层错误
        assertThat(denied.body()).contains("OAUTH_SCOPE_REQUIRED");
        assertThat(denied.body()).contains("project:read");
    }

    @Test
    void tokenWithoutMcpScopeCannotCallAnyTool() throws Exception {
        // 连 "mcp" 总开关都没有:任何工具都拒绝
        String accessToken = obtainUserAccessTokenViaAuthorizationCode("profile");

        HttpResponse<String> init = mcpPost(initializeRequest(), accessToken, null);
        assertThat(init.statusCode()).isEqualTo(200);
        String sessionId = init.headers().firstValue("mcp-session-id").orElse(null);

        String listProjects = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"project.list\",\"arguments\":{}}}";
        HttpResponse<String> denied = mcpPost(listProjects, accessToken, sessionId);
        assertThat(denied.statusCode()).isEqualTo(200);
        assertThat(denied.body()).contains("OAUTH_SCOPE_REQUIRED");
        assertThat(denied.body()).contains("mcp");
    }

    // ---------- helpers ----------

    private HttpResponse<String> mcpPost(String json, String bearer, String sessionId) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer)
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (sessionId != null) {
            builder.header("mcp-session-id", sessionId);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** 完整授权码流程(登录->consent->code->token),返回 access token;scope 子集由参数决定。 */
    private String obtainUserAccessTokenViaAuthorizationCode() throws Exception {
        return obtainUserAccessTokenViaAuthorizationCode("profile mcp");
    }

    private String obtainUserAccessTokenViaAuthorizationCode(String scope) throws Exception {
        String state = "st-" + UUID.randomUUID();
        String codeChallenge = OAuthTestSupport.base64Url(MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII)));
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=" + java.net.URLEncoder.encode(scope, StandardCharsets.UTF_8)
                + "&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";

        Cookie session = OAuthTestSupport.login(httpClient, baseUrl);
        HttpResponse<String> first = OAuthTestSupport.httpGet(httpClient,
                baseUrl + "/oauth2/authorize?" + query, session);
        assertThat(first.statusCode()).isEqualTo(302);

        // consent 信息 + 同意(勾选与请求一致的 scope 集合)
        HttpHeaders consentHeaders = OAuthTestSupport.consentHeaders(httpClient, baseUrl, session);
        Map<String, Object> decideBody = Map.of(
                "clientId", "whartonto-mcp-demo", "approve", true,
                "scopes", java.util.Arrays.asList(scope.split("\\s+")), "query", query);
        org.springframework.http.ResponseEntity<Map> decideResponse = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(MAPPER.writeValueAsString(decideBody), consentHeaders), Map.class);
        assertThat(decideResponse.getStatusCode().value()).isEqualTo(200);

        HttpResponse<String> second = OAuthTestSupport.httpGet(httpClient,
                baseUrl + "/oauth2/authorize?" + query, session);
        assertThat(second.statusCode()).isEqualTo(302);
        String callback = second.headers().firstValue("Location").orElseThrow();
        assertThat(callback).startsWith(REDIRECT_URI + "?code=");
        String code = OAuthTestSupport.extractParam(callback, "code");

        StringBuilder form = new StringBuilder();
        form.append("grant_type=authorization_code")
                .append("&code=").append(code)
                .append("&redirect_uri=").append(java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8))
                .append("&client_id=whartonto-mcp-demo")
                .append("&code_verifier=").append(codeVerifier);
        HttpResponse<String> tokenResponse = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/oauth2/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(tokenResponse.statusCode()).isEqualTo(200);
        return MAPPER.readTree(tokenResponse.body()).path("access_token").asText();
    }

    private static String initializeRequest() {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\","
                + "\"params\":{\"protocolVersion\":\"2025-06-18\","
                + "\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"oauth-e2e\",\"version\":\"1.0\"}}}";
    }

    private static String toolsListRequest() {
        return "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}";
    }
}
