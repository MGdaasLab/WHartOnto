package com.mgdaas.whartonto.identity.oauth.config;

import com.mgdaas.whartonto.identity.security.SessionAuthenticationFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * SAS 授权链专用的会话认证包装(WHONTO-103):
 * 浏览器直连 /oauth2/authorize 时可能带着已失效的 WHARTONTO_SESSION cookie
 * (API 重启、会话过期、撤销授权后残留)。主链对失效会话返回 401 JSON 是对的
 * (SPA 监听该事件跳登录),但授权端点上那是死胡同:浏览器会看到一页 JSON,
 * 既不跳登录也不跳 consent。
 *
 * 包装策略:会话失效时仅清除 cookie 并放行,让请求以未认证状态走到
 * OAuth2ServerConfig.consentRedirectEntryPoint,302 到前端 /oauth/consent,
 * 前端检测未登录渲染登录页,登录后回到同一路径继续授权。
 */
public class OAuthSessionRelaxedFilter extends OncePerRequestFilter {

    private final SessionAuthenticationFilter delegate;

    public OAuthSessionRelaxedFilter(SessionAuthenticationFilter delegate) {
        this.delegate = delegate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            delegate.authenticateRelaxed(request, response);
        } catch (SessionAuthenticationFilter.InvalidSessionException exception) {
            // 失效 cookie:清掉,继续未认证
            exception.clearCookie(response);
        }
        filterChain.doFilter(request, response);
    }
}
