package com.mgdaas.whartonto.identity.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.session.AuthSession;
import com.mgdaas.whartonto.identity.session.AuthSessionCookieService;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Resolves the server-side browser session into the request security contexts. */
@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {
    private final AuthSessionCookieService cookieService;
    private final AuthSessionService sessionService;
    private final UserAccountMapper userAccountMapper;
    private final ObjectMapper objectMapper;

    public SessionAuthenticationFilter(
            AuthSessionCookieService cookieService,
            AuthSessionService sessionService,
            UserAccountMapper userAccountMapper,
            ObjectMapper objectMapper
    ) {
        this.cookieService = cookieService;
        this.sessionService = sessionService;
        this.userAccountMapper = userAccountMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            var sessionId = cookieService.read(request);
            if (sessionId.isEmpty()) {
                filterChain.doFilter(request, response);
                return;
            }

            var session = sessionService.resolve(sessionId.get());
            if (session.isEmpty()) {
                handleInvalidSession(request, response, filterChain);
                return;
            }

            var authenticated = authenticate(session.get());
            if (authenticated.isEmpty()) {
                handleInvalidSession(request, response, filterChain);
                return;
            }

            UserAccount user = authenticated.get();
            CurrentUser currentUser = new CurrentUser(
                    user.getId(),
                    user.getUsername(),
                    user.getDisplayName(),
                    user.getEmail(),
                    user.getSecurityVersion(),
                    session.get().strategy());
            CurrentUserContext.set(currentUser);
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(
                            currentUser,
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_USER"))));
            filterChain.doFilter(request, response);
        } finally {
            CurrentUserContext.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private Optional<UserAccount> authenticate(AuthSession session) {
        return userAccountMapper.findActiveById(session.userId())
                .filter(user -> user.getSecurityVersion() == session.securityVersion());
    }

    private void handleInvalidSession(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws IOException, ServletException {
        if (isPublicAuthEntry(request)) {
            cookieService.clear(response);
            filterChain.doFilter(request, response);
            return;
        }
        writeInvalidSession(response);
    }

    private boolean isPublicAuthEntry(HttpServletRequest request) {
        String contextPath = request.getContextPath();
        String uri = request.getRequestURI();
        String path = (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath))
                ? uri.substring(contextPath.length())
                : uri;
        String method = request.getMethod();
        if ("GET".equalsIgnoreCase(method)) {
            return "/api/v1/auth/config".equals(path);
        }
        return "POST".equalsIgnoreCase(method) && "/api/v1/auth/session".equals(path);
    }

    private void writeInvalidSession(HttpServletResponse response) throws IOException {
        cookieService.clear(response);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(),
                ApiResponse.error("AUTH_SESSION_INVALID", "Authentication session is invalid"));
    }

    /** 失效会话的细节,供 relaxed 模式(SAS 授权链)清 cookie 后放行。 */
    public static final class InvalidSessionException extends RuntimeException {
        private final transient AuthSessionCookieService cookieService;

        InvalidSessionException(AuthSessionCookieService cookieService) {
            super("session invalid");
            this.cookieService = cookieService;
        }

        public void clearCookie(HttpServletResponse response) {
            cookieService.clear(response);
        }
    }

    /**
     * relaxed 变体:解析会话并建立安全上下文;cookie 缺失时静默放行(未认证),
     * 会话失效时抛 InvalidSessionException 由调用方决定(清 cookie 放行 vs 401)。
     * 供 SAS 授权链的 OAuthSessionRelaxedFilter 使用,主链不走此路径。
     */
    public void authenticateRelaxed(HttpServletRequest request, HttpServletResponse response) {
        var sessionId = cookieService.read(request);
        if (sessionId.isEmpty()) {
            return;
        }
        var session = sessionService.resolve(sessionId.get());
        if (session.isEmpty()) {
            throw new InvalidSessionException(cookieService);
        }
        var authenticated = authenticate(session.get());
        if (authenticated.isEmpty()) {
            throw new InvalidSessionException(cookieService);
        }
        UserAccount user = authenticated.get();
        CurrentUser currentUser = new CurrentUser(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getEmail(),
                user.getSecurityVersion(),
                session.get().strategy());
        CurrentUserContext.set(currentUser);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        currentUser,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
