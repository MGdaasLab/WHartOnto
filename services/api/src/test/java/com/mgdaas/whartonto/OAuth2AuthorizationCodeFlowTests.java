package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.Base64Utils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-103 验收核心:内置授权服务器 授权码 + PKCE 全流程(H2 环境)。
 * 链路:登录 -> /oauth2/authorize(302 consent)-> 前端调 /api/v1/oauth/consent 拉取信息
 * -> decide 同意 -> 继续 authorize 拿 code -> /oauth2/token 换 JWT。
 *
 * OAuth 2.1 语义:public client(PKCE,无 secret)不签发 refresh token —— 与 SAS 一致;
 * refresh 轮换由 confidential client 验证(见 confidentialClientRefreshRotationAndRevocation)。
 *
 * 注:SAS 开启 issuer 后,端点 matcher 校验请求地址与 issuer 一致,故用固定端口。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {"server.port=18099", "whartonto.oauth.issuer-uri=http://127.0.0.1:18099"})
@ActiveProfiles("test")
class OAuth2AuthorizationCodeFlowTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REDIRECT_URI = "http://localhost:8765/callback";
    private static final String CONFIDENTIAL_CLIENT_ID = "whoc-test-confidential";
    private static final String CONFIDENTIAL_REDIRECT = "http://localhost:8766/callback";
    private static final String CONFIDENTIAL_SECRET = "test-secret-1";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final RestTemplate restTemplate = createLenientRestTemplate();
    private String baseUrl;
    private Cookie adminCookie;
    private String codeVerifier;
    private String codeChallenge;
    private String state;

    @BeforeEach
    void setUp() throws Exception {
        baseUrl = "http://127.0.0.1:18099";
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CONFIDENTIAL_CLIENT_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type LIKE 'OAUTH%'");
        codeVerifier = base64Url(("verifier-" + UUID.randomUUID()).getBytes(StandardCharsets.US_ASCII));
        codeChallenge = base64Url(MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII)));
        state = "st-" + UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE client_id = ?", CONFIDENTIAL_CLIENT_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type LIKE 'OAUTH%'");
    }

    @Test
    void fullAuthorizationCodeWithPkceFlowForPublicClient() throws Exception {
        adminCookie = login();

        // 1) authorize:已登录但未同意 -> 302 到前端 consent 页
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=profile%20mcp&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";
        HttpResponse<String> firstAuthorize = httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);
        assertThat(firstAuthorize.statusCode()).isEqualTo(302);
        assertThat(firstAuthorize.headers().firstValue("Location").orElseThrow())
                .contains("/oauth/consent");

        // 2) 前端 consent 信息接口:返回客户端开通的全量 scope(请求的标记 requested)
        ResponseEntity<Map> consentInfo = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent?client_id=whartonto-mcp-demo&scope=profile%20mcp&query="
                        + java.net.URLEncoder.encode(query, StandardCharsets.UTF_8)),
                HttpMethod.GET, new HttpEntity<>(sessionHeaders()), Map.class);
        assertThat(consentInfo.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> info = (Map<String, Object>) ((Map<String, Object>) consentInfo.getBody()).get("data");
        assertThat(String.valueOf(info.get("clientName"))).isEqualTo("WhartOnto MCP 演示客户端");
        assertThat(String.valueOf(info.get("continueUri"))).contains("/oauth2/authorize");
        @SuppressWarnings("unchecked")
        java.util.List<Map<String, Object>> infoScopes =
                (java.util.List<Map<String, Object>>) info.get("scopes");
        assertThat(infoScopes).extracting(entry -> String.valueOf(entry.get("name")))
                .containsExactlyInAnyOrder("mcp", "profile", "project:read", "project:write",
                        "ontology:read", "ontology:write", "object:read", "object:write",
                        "integration:read", "integration:write", "ai:read", "action:execute");
        assertThat(infoScopes).extracting(entry -> entry.get("requested"))
                .containsExactlyInAnyOrder(true, true, false, false, false, false, false,
                        false, false, false, false, false);

        // 3) decide:同意(勾选 profile + mcp,即请求的子集)
        String decideBody = MAPPER.writeValueAsString(Map.of(
                "clientId", "whartonto-mcp-demo", "approve", true,
                "scopes", java.util.List.of("profile", "mcp"), "query", query));
        ResponseEntity<Map> decide = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(decideBody, consentHeaders()), Map.class);
        assertThat(decide.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> decideData = (Map<String, Object>) decide.getBody().get("data");
        String continueUri = String.valueOf(decideData.get("continueUri"));
        assertThat(continueUri).contains("/oauth2/authorize");

        // 4) 继续 authorize:302 回调带 code
        HttpResponse<String> secondAuthorize = httpGet(continueUri.startsWith("http")
                ? continueUri : baseUrl + continueUri, adminCookie);
        assertThat(secondAuthorize.statusCode()).isEqualTo(302);
        String callback = secondAuthorize.headers().firstValue("Location").orElseThrow();
        assertThat(callback).startsWith(REDIRECT_URI + "?code=");
        assertThat(callback).contains("state=" + state);
        String code = extractParam(callback, "code");

        // 5) token 端点换 JWT(PKCE,public client 无 secret)
        JsonNode tokenResponse = requestPublicToken(code);
        assertThat(tokenResponse.has("access_token")).isTrue();
        // OAuth 2.1 + SAS:public client 不签发 refresh token
        assertThat(tokenResponse.has("refresh_token")).isFalse();
        assertThat(tokenResponse.path("token_type").asText()).isEqualTo("Bearer");

        // 6) 解码 JWT:sub=admin uuid、security_version、client_id、scope
        JsonNode claims = decodeJwt(tokenResponse.path("access_token").asText());
        assertThat(claims.path("sub").asText())
                .isEqualTo("00000000-0000-0000-0000-000000000001");
        assertThat(claims.has("security_version")).isTrue();
        assertThat(claims.path("client_id").asText()).isEqualTo("whartonto-mcp-demo");
        assertThat(claims.path("scope").toString()).contains("profile").contains("mcp");
        assertThat(claims.path("preferred_username").asText()).isEqualTo("admin");

        // 7) authorization_code 重放拒绝
        ResponseEntity<Map> codeReplay = tryPublicToken(code);
        assertThat(codeReplay.getStatusCode().value()).isEqualTo(400);

        // 8) 已记录 consent:再走 authorize 直接 302 code(不再跳 consent)
        HttpResponse<String> thirdAuthorize = httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);
        assertThat(thirdAuthorize.statusCode()).isEqualTo(302);
        assertThat(thirdAuthorize.headers().firstValue("Location").orElseThrow())
                .startsWith(REDIRECT_URI + "?code=");

        // 9) 审计:同意与令牌签发
        Integer grantedEvents = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'OAUTH_CONSENT_GRANTED'",
                Integer.class);
        assertThat(grantedEvents).isGreaterThanOrEqualTo(1);
    }

    @Test
    void confidentialClientRefreshRotationAndCodeReplayRejected() throws Exception {
        insertConfidentialClient();
        adminCookie = login();

        String query = "response_type=code&client_id=" + CONFIDENTIAL_CLIENT_ID
                + "&redirect_uri=" + java.net.URLEncoder.encode(CONFIDENTIAL_REDIRECT, StandardCharsets.UTF_8)
                + "&scope=profile%20object:read&state=" + state;
        // 无 PKCE:confidential client 不强制;同意流程同上
        HttpResponse<String> firstAuthorize = httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);
        assertThat(firstAuthorize.statusCode()).isEqualTo(302);

        String decideBody = MAPPER.writeValueAsString(Map.of(
                "clientId", CONFIDENTIAL_CLIENT_ID, "approve", true, "query", query));
        restTemplate.exchange(URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(decideBody, consentHeaders()), Map.class);

        HttpResponse<String> secondAuthorize = httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);
        assertThat(secondAuthorize.statusCode()).isEqualTo(302);
        String callback = secondAuthorize.headers().firstValue("Location").orElseThrow();
        assertThat(callback).startsWith(CONFIDENTIAL_REDIRECT + "?code=");
        String code = extractParam(callback, "code");

        // Basic 认证换 token:confidential client 签发 access + refresh
        JsonNode tokenResponse = requestConfidentialToken(code);
        assertThat(tokenResponse.has("access_token")).isTrue();
        assertThat(tokenResponse.has("refresh_token")).isTrue();
        String refreshToken = tokenResponse.path("refresh_token").asText();

        // 刷新轮换:新对签发,旧 refresh 立即失效
        JsonNode refreshed = requestConfidentialRefresh(refreshToken);
        assertThat(refreshed.has("access_token")).isTrue();
        String newRefresh = refreshed.path("refresh_token").asText();
        assertThat(newRefresh).isNotEqualTo(refreshToken);
        ResponseEntity<Map> replay = tryConfidentialRefresh(refreshToken);
        assertThat(replay.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void denyConsentRedirectsWithAccessDenied() throws Exception {
        adminCookie = login();
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=profile&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";
        // 先建立 OAuth2AuthorizationRequest(state 需要 SAS 侧先见到请求)
        httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);

        String decideBody = MAPPER.writeValueAsString(Map.of(
                "clientId", "whartonto-mcp-demo", "approve", false, "query", query));
        ResponseEntity<Map> decide = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(decideBody, consentHeaders()), Map.class);
        assertThat(decide.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> decideData = (Map<String, Object>) decide.getBody().get("data");
        assertThat(String.valueOf(decideData.get("continueUri")))
                .contains("error=access_denied")
                .contains("state=" + state);

        Integer denied = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'OAUTH_CONSENT_DENIED'", Integer.class);
        assertThat(denied).isGreaterThanOrEqualTo(1);
    }

    @Test
    void grantedScopeSubsetIsWhatTheUserSelectedNotWhatWasRequested() throws Exception {
        adminCookie = login();

        // 请求 2 个 scope,但用户在 consent 页只勾选 profile
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=profile%20mcp&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";
        httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);

        String decideBody = MAPPER.writeValueAsString(Map.of(
                "clientId", "whartonto-mcp-demo", "approve", true,
                "scopes", java.util.List.of("profile"), "query", query));
        ResponseEntity<Map> decide = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(decideBody, consentHeaders()), Map.class);
        assertThat(decide.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> decideData = (Map<String, Object>) decide.getBody().get("data");
        // 续行 URI 的 scope 已被重写为用户勾选的子集(只断言 scope 参数,避免随机 challenge 撞子串)
        java.net.URI continueUriParsed = java.net.URI.create(
                "http://localhost" + decideData.get("continueUri"));
        java.util.Map<String, String> params = new java.util.LinkedHashMap<>();
        for (String pair : continueUriParsed.getRawQuery().split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                params.put(pair.substring(0, eq), pair.substring(eq + 1));
            }
        }
        assertThat(params.get("scope")).isEqualTo("profile");

        HttpResponse<String> secondAuthorize = httpGet(
                baseUrl + decideData.get("continueUri"), adminCookie);
        assertThat(secondAuthorize.statusCode()).isEqualTo(302);
        String callback = secondAuthorize.headers().firstValue("Location").orElseThrow();
        String code = extractParam(callback, "code");

        JsonNode tokenResponse = requestPublicToken(code);
        JsonNode claims = decodeJwt(tokenResponse.path("access_token").asText());
        assertThat(claims.path("scope").toString()).contains("profile");
        assertThat(claims.path("scope").toString()).doesNotContain("mcp");
    }

    /**
     * 回归:SAS consentPage 302 会把 authorize query 裁成 scope/client_id/state
     * (丢 response_type/redirect_uri/code_challenge)。consent 页以此残缺 query 调 decide,
     * decide 必须按 SAS consent state 从 oauth_authorization.attributes 恢复完整参数,
     * 续行才能通过强制 PKCE 校验签发 code —— 否则 400(用户撤销授权后重新授权可稳定复现)。
     */
    @Test
    void truncatedConsentQueryIsRestoredFromAuthorizationAttributes() throws Exception {
        adminCookie = login();

        // 原始完整授权请求(登录态,consent 已在 setUp 清理)
        String query = "response_type=code&client_id=whartonto-mcp-demo"
                + "&redirect_uri=" + java.net.URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&scope=profile%20mcp&state=" + state
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";
        HttpResponse<String> first = httpGet(baseUrl + "/oauth2/authorize?" + query, adminCookie);
        assertThat(first.statusCode()).isEqualTo(302);
        // SAS 302 consent 页的 query:只剩 scope/client_id/state(SAS 新 state)
        String consentPageLocation = first.headers().firstValue("Location").orElseThrow();
        String truncatedQuery = consentPageLocation.substring(consentPageLocation.indexOf('?') + 1);
        assertThat(truncatedQuery).contains("state=");
        assertThat(truncatedQuery).doesNotContain("response_type");

        // consent 页以残缺 query 提交 decide
        String decideBody = MAPPER.writeValueAsString(Map.of(
                "clientId", "whartonto-mcp-demo", "approve", true,
                "scopes", java.util.List.of("profile", "mcp"), "query", truncatedQuery));
        ResponseEntity<Map> decide = restTemplate.exchange(
                URI.create(baseUrl + "/api/v1/oauth/consent/decide"), HttpMethod.POST,
                new HttpEntity<>(decideBody, consentHeaders()), Map.class);
        assertThat(decide.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> decideData = (Map<String, Object>) decide.getBody().get("data");
        String continueUri = String.valueOf(decideData.get("continueUri"));
        // 恢复后的续行 URI 必须带全套参数
        assertThat(continueUri).contains("response_type=code");
        assertThat(continueUri).contains("code_challenge=");
        assertThat(continueUri).contains("redirect_uri=");

        // 续行签发 code(修复前这里是 400)
        HttpResponse<String> second = httpGet(baseUrl + continueUri, adminCookie);
        assertThat(second.statusCode()).isEqualTo(302);
        String callback = second.headers().firstValue("Location").orElseThrow();
        assertThat(callback).startsWith(REDIRECT_URI + "?code=");

        // code 换 token 并校验 scope
        String code = extractParam(callback, "code");
        JsonNode tokenResponse = requestPublicToken(code);
        assertThat(decodeJwt(tokenResponse.path("access_token").asText()).path("scope").toString())
                .contains("profile").contains("mcp");
    }

    // ---------- helpers ----------

    /** 4xx/5xx 不抛异常,便于断言 OAuth 错误响应。 */
    private static RestTemplate createLenientRestTemplate() {
        RestTemplate template = new RestTemplate();
        template.setErrorHandler(new org.springframework.web.client.ResponseErrorHandler() {
            @Override
            public boolean hasError(org.springframework.http.client.ClientHttpResponse response) {
                return false;
            }

            @Override
            public void handleError(org.springframework.http.client.ClientHttpResponse response) {
            }
        });
        return template;
    }

    private void insertConfidentialClient() {
        String bcryptHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode(CONFIDENTIAL_SECRET);
        jdbcTemplate.update("""
                        INSERT INTO oauth_client (id, client_id, client_secret_hash, client_name, redirect_uris,
                            scopes, grant_types, require_proof_key, require_consent, status)
                        VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, TRUE, 'ENABLED')
                        """,
                UUID.randomUUID(), CONFIDENTIAL_CLIENT_ID, bcryptHash,
                "测试机密客户端", CONFIDENTIAL_REDIRECT, "profile object:read",
                "authorization_code,refresh_token");
    }

    private Cookie login() throws Exception {
        // 先 GET 拿 XSRF-TOKEN cookie,再带 CSRF 头建立会话
        String csrf = fetchCsrfToken();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/session"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"admin\",\"password\":\"admin\"}"));
        if (csrf != null) {
            builder.header("Cookie", "XSRF-TOKEN=" + java.net.URLEncoder.encode(csrf, StandardCharsets.UTF_8));
            builder.header("X-XSRF-TOKEN", csrf);
        }
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.headers().allValues("set-cookie").stream()
                .map(value -> value.split(";", 2)[0])
                .map(value -> new Cookie(value.split("=", 2)[0], value.split("=", 2)[1]))
                .filter(cookie -> "WHARTONTO_SESSION".equals(cookie.getName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no session cookie"));
    }

    /** 从任意带 XSRF-TOKEN set-cookie 的响应读取 CSRF token(CookieCsrfTokenRepository)。 */
    private String fetchCsrfToken() throws Exception {
        HttpResponse<String> response = httpClient.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/config")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        return response.headers().allValues("set-cookie").stream()
                .filter(value -> value.startsWith("XSRF-TOKEN="))
                .map(value -> value.split(";", 2)[0].substring("XSRF-TOKEN=".length()))
                .map(java.net.URLDecoder::decode)
                .findFirst()
                .orElse(null);
    }

    private HttpHeaders sessionHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.COOKIE, adminCookie.getName() + "=" + adminCookie.getValue());
        return headers;
    }

    private HttpHeaders consentHeaders() throws Exception {
        HttpHeaders headers = sessionHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String csrf = fetchCsrfToken();
        if (csrf != null) {
            headers.add(HttpHeaders.COOKIE,
                    adminCookie.getName() + "=" + adminCookie.getValue()
                            + "; XSRF-TOKEN=" + java.net.URLEncoder.encode(csrf, StandardCharsets.UTF_8));
            headers.add("X-XSRF-TOKEN", csrf);
        }
        return headers;
    }

    private HttpResponse<String> httpGet(String url, Cookie session) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).GET();
        if (session != null) {
            builder.header(HttpHeaders.COOKIE, session.getName() + "=" + session.getValue());
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode requestPublicToken(String code) {
        ResponseEntity<Map> response = tryPublicToken(code);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return MAPPER.convertValue(response.getBody(), JsonNode.class);
    }

    private ResponseEntity<Map> tryPublicToken(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", REDIRECT_URI);
        form.add("client_id", "whartonto-mcp-demo");
        form.add("code_verifier", codeVerifier);
        return postTokenForm(form, null);
    }

    private JsonNode requestConfidentialToken(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", CONFIDENTIAL_REDIRECT);
        return expectOk(postTokenForm(form, basicAuth(CONFIDENTIAL_CLIENT_ID, CONFIDENTIAL_SECRET)));
    }

    private JsonNode requestConfidentialRefresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return expectOk(postTokenForm(form, basicAuth(CONFIDENTIAL_CLIENT_ID, CONFIDENTIAL_SECRET)));
    }

    private ResponseEntity<Map> tryConfidentialRefresh(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        return postTokenForm(form, basicAuth(CONFIDENTIAL_CLIENT_ID, CONFIDENTIAL_SECRET));
    }

    private ResponseEntity<Map> postTokenForm(MultiValueMap<String, String> form, String basicAuth) {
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
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + "/oauth2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            if (basicAuth != null) {
                request.header(HttpHeaders.AUTHORIZATION, basicAuth);
            }
            HttpResponse<String> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
            Map<?, ?> parsed = response.statusCode() >= 400 && (response.body() == null || response.body().isBlank())
                    ? Map.of()
                    : MAPPER.readValue(response.body(), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> result = (Map<String, Object>) parsed;
            return ResponseEntity.status(response.statusCode()).body(result);
        } catch (Exception exception) {
            throw new IllegalStateException("token request failed", exception);
        }
    }

    private static String basicAuth(String username, String password) {
        return "Basic " + Base64Utils.encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode expectOk(ResponseEntity<Map> response) {
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return MAPPER.convertValue(response.getBody(), JsonNode.class);
    }

    private static String extractParam(String url, String name) {
        String query = url.substring(url.indexOf('?') + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && name.equals(pair.substring(0, eq))) {
                return pair.substring(eq + 1);
            }
        }
        throw new IllegalArgumentException("param not found: " + name);
    }

    private static JsonNode decodeJwt(String token) throws Exception {
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        return MAPPER.readTree(payload);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
