package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** OAuth 集成测试共享工具:会话登录/CSRF/HTTP 辅助。 */
final class OAuthTestSupport {

    static final ObjectMapper MAPPER = new ObjectMapper();

    private OAuthTestSupport() {
    }

    /** 4xx/5xx 不抛异常,便于断言 OAuth 错误响应。 */
    static RestTemplate lenientRestTemplate() {
        RestTemplate template = new RestTemplate();
        template.setErrorHandler(new ResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                return false;
            }

            @Override
            public void handleError(ClientHttpResponse response) {
            }
        });
        return template;
    }

    /** 通过真实 HTTP 建立管理员会话(先取 XSRF,再 POST 登录)。 */
    static Cookie login(HttpClient httpClient, String baseUrl) throws Exception {
        String csrf = fetchCsrfToken(httpClient, baseUrl);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/auth/session"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"username\":\"admin\",\"password\":\"admin\"}"));
        if (csrf != null) {
            builder.header("Cookie", "XSRF-TOKEN="
                    + java.net.URLEncoder.encode(csrf, StandardCharsets.UTF_8));
            builder.header("X-XSRF-TOKEN", csrf);
        }
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("login failed: " + response.statusCode() + " " + response.body());
        }
        return response.headers().allValues("set-cookie").stream()
                .map(value -> value.split(";", 2)[0])
                .map(value -> new Cookie(value.split("=", 2)[0], value.split("=", 2)[1]))
                .filter(cookie -> "WHARTONTO_SESSION".equals(cookie.getName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("no session cookie: " + response.headers().map()));
    }

    /** 从任意带 XSRF-TOKEN set-cookie 的响应读取 CSRF token(CookieCsrfTokenRepository)。 */
    static String fetchCsrfToken(HttpClient httpClient, String baseUrl) throws Exception {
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

    /** consent POST 所需头:会话 cookie + XSRF-TOKEN cookie + CSRF 头 + JSON。 */
    static HttpHeaders consentHeaders(HttpClient httpClient, String baseUrl, Cookie session) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String csrf = fetchCsrfToken(httpClient, baseUrl);
        String cookie = session.getName() + "=" + session.getValue();
        if (csrf != null) {
            cookie += "; XSRF-TOKEN=" + java.net.URLEncoder.encode(csrf, StandardCharsets.UTF_8);
            headers.add("X-XSRF-TOKEN", csrf);
        }
        headers.add(HttpHeaders.COOKIE, cookie);
        return headers;
    }

    static HttpResponse<String> httpGet(HttpClient httpClient, String url, Cookie session) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).GET();
        if (session != null) {
            builder.header(HttpHeaders.COOKIE, session.getName() + "=" + session.getValue());
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    static String extractParam(String url, String name) {
        String query = url.substring(url.indexOf('?') + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && name.equals(pair.substring(0, eq))) {
                return pair.substring(eq + 1);
            }
        }
        throw new IllegalArgumentException("param not found: " + name);
    }

    static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
