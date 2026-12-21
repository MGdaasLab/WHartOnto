package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * /mcp 专用 Bearer 认证过滤器,双轨:
 * ① PAT(whonto_ 前缀)-> api_token 表校验;
 * ② JWT(MCP OAuth 2.1 授权码流程签发的 access token)-> JWKS 验签 + 平台用户身份映射。
 *
 * 401 响应带 WWW-Authenticate 头(RFC 9728 resource_metadata),规范 MCP 客户端据此
 * 自动发起 OAuth 浏览器登录流程。
 *
 * 匿名 catalog 开关(whartonto.mcp.anonymous-catalog,默认关):开启后,无凭据的
 * initialize 与 tools/list 放行——工具清单是公共元数据(菜单挂门口),供宿主
 * (如外部 per-user MCP connector)做目录发现;tools/call 等数据面仍强制 Bearer(点菜刷卡)。
 * 判定需预读 body,读取后以缓存字节包装 request 再放行,保证下游 Servlet 可重读。
 * 与 Cookie 会话认证互不影响;无 Bearer 头时放行到授权检查(最终 401)。
 */
@Component
public class McpBearerAuthFilter extends OncePerRequestFilter {
    public static final String REQUEST_ATTRIBUTE_CURRENT_USER = "whartonto.mcp.currentUser";
    static final String BEARER_PREFIX = "Bearer ";
    static final String WWW_AUTHENTICATE_FORMAT =
            "Bearer resource_metadata=\"%s/.well-known/oauth-protected-resource\"";
    static final Set<String> ANONYMOUS_CATALOG_METHODS = Set.of("initialize", "tools/list");
    static final String ATTR_CACHED_BODY = "whartonto.mcp.cachedBody";
    static final String ANONYMOUS_CATALOG_PRINCIPAL = "whartonto.anonymousCatalog";

    private final ApiTokenService apiTokenService;
    private final McpJwtAuthenticator jwtAuthenticator;
    private final String resourceBaseUri;
    private final boolean anonymousCatalog;
    private final ObjectMapper objectMapper;

    public McpBearerAuthFilter(
            ApiTokenService apiTokenService,
            McpJwtAuthenticator jwtAuthenticator,
            ObjectMapper objectMapper,
            @Value("${whartonto.mcp.resource-base-uri:http://localhost:8080}") String resourceBaseUri,
            @Value("${whartonto.mcp.anonymous-catalog:false}") boolean anonymousCatalog) {
        this.apiTokenService = apiTokenService;
        this.jwtAuthenticator = jwtAuthenticator;
        this.objectMapper = objectMapper;
        this.resourceBaseUri = resourceBaseUri;
        this.anonymousCatalog = anonymousCatalog;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/mcp");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            if (anonymousCatalog && "POST".equalsIgnoreCase(request.getMethod())) {
                CachedBody cached = CachedBody.read(request);
                if (cached != null && isAnonymousCatalogMethod(cached.body())) {
                    try {
                        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                                ANONYMOUS_CATALOG_PRINCIPAL, null,
                                List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS_CATALOG"))));
                        filterChain.doFilter(new CachedBodyRequest(request, cached.body()), response);
                        return;
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                }
            }
            // MCP 规范:无凭据访问 /mcp 也应返回 401 + WWW-Authenticate,引导客户端进入 OAuth 流程
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, wwwAuthenticateHeader());
            response.getWriter().write("{\"error\":\"invalid_token\",\"message\":\"Bearer token is required\"}");
            return;
        }
        String rawToken = authorization.substring(BEARER_PREFIX.length()).trim();
        CurrentUser user = authenticate(rawToken);
        if (user == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, wwwAuthenticateHeader());
            response.getWriter().write("{\"error\":\"invalid_token\",\"message\":\"Bearer token is invalid or revoked\"}");
            return;
        }
        request.setAttribute(REQUEST_ATTRIBUTE_CURRENT_USER, user);
        try {
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** 匿名白名单判定:JSON-RPC method 为 initialize 或 tools/list;解析失败不放行(宁紧勿松)。 */
    private boolean isAnonymousCatalogMethod(byte[] body) {
        try {
            JsonNode root = objectMapper.readTree(new String(body, StandardCharsets.UTF_8));
            return ANONYMOUS_CATALOG_METHODS.contains(root.path("method").asText(""));
        } catch (IOException exception) {
            return false;
        }
    }

    private CurrentUser authenticate(String rawToken) {
        if (rawToken.startsWith(ApiTokenService.TOKEN_PREFIX)) {
            return apiTokenService.authenticate(rawToken).orElse(null);
        }
        return jwtAuthenticator.authenticate(rawToken).orElse(null);
    }

    private String wwwAuthenticateHeader() {
        String base = resourceBaseUri == null || resourceBaseUri.isBlank()
                ? "http://localhost:8080"
                : resourceBaseUri.replaceAll("/$", "");
        return WWW_AUTHENTICATE_FORMAT.formatted(base);
    }

    /** body 一次性读入缓存;读失败返回 null(按不可判定处理,拒绝放行)。 */
    private record CachedBody(byte[] bytes) {
        static CachedBody read(HttpServletRequest request) {
            try (ServletInputStream in = request.getInputStream();
                 ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                in.transferTo(buffer);
                return new CachedBody(buffer.toByteArray());
            } catch (IOException exception) {
                return null;
            }
        }

        byte[] body() {
            return bytes;
        }
    }

    /** 下游可重复读 body 的包装。 */
    static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            return new CachedBodyInputStream(body);
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(
                    getInputStream(), StandardCharsets.UTF_8));
        }
    }

    static final class CachedBodyInputStream extends ServletInputStream {
        private final byte[] body;
        private int index = 0;

        CachedBodyInputStream(byte[] body) {
            this.body = body;
        }

        @Override
        public boolean isFinished() {
            return index >= body.length;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
        }

        @Override
        public int read() {
            return index < body.length ? body[index++] & 0xff : -1;
        }
    }
}
