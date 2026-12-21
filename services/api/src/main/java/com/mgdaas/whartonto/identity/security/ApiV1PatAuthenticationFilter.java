package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.identity.service.ApiTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * /api/v1/** 的 PAT Bearer 认证过滤器(CLI/脚本 Agent 的 REST 直连通道,
 * 见 docs/mcp-server.md 与技能包 references/REST-API.md)。
 *
 * 行为契约:
 * - 携带 Bearer PAT(whonto_ 前缀)且有效 -> 建立 CurrentUserContext + SecurityContext,
 *   PAT 优先于会话 cookie(显式凭据胜过隐式会话);
 * - 无 Authorization 头 -> 静默放行,交给会话过滤链(浏览器路径不受影响);
 * - 携带 Bearer 但非 whonto_ 前缀 -> 静默放行(JWT 轨道仅用于 /mcp;REST 直连只认 PAT);
 * - 携带 PAT 但无效/吊销 -> 401(envelope)。
 *
 * scope 门禁在 {@link RestScopeGate} 按路径域执行,语义与 MCP 工具 scope 一致。
 */
@Component
public class ApiV1PatAuthenticationFilter extends OncePerRequestFilter {
    private final ApiTokenService apiTokenService;
    private final RestScopeGate restScopeGate;

    public ApiV1PatAuthenticationFilter(ApiTokenService apiTokenService, RestScopeGate restScopeGate) {
        this.apiTokenService = apiTokenService;
        this.restScopeGate = restScopeGate;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }
        String rawToken = authorization.substring("Bearer ".length()).trim();
        if (!rawToken.startsWith(ApiTokenService.TOKEN_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        Optional<CurrentUser> authenticated = apiTokenService.authenticate(rawToken);
        if (authenticated.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"success\":false,\"errorCode\":\"AUTH_INVALID_TOKEN\",\"message\":\"Bearer token is invalid or revoked\"}");
            return;
        }
        CurrentUser user = authenticated.get();
        String denial = restScopeGate.deniedScope(request.getRequestURI(), request.getMethod(), user);
        if (denial != null) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write(
                    "{\"success\":false,\"errorCode\":\"OAUTH_SCOPE_REQUIRED\",\"message\":\""
                            + denial.replace("\"", "\\\"") + "\"}");
            return;
        }
        CurrentUserContext.set(user);
        // 标记有效 PAT,供 CsrfFilter 的 PatBearerCsrfProtectionMatcher 免二次查库
        request.setAttribute(PatBearerCsrfProtectionMatcher.PAT_AUTHENTICATED_ATTRIBUTE, Boolean.TRUE);
        try {
            SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    user, null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
            filterChain.doFilter(request, response);
        } finally {
            CurrentUserContext.clear();
            SecurityContextHolder.clearContext();
        }
    }
}
