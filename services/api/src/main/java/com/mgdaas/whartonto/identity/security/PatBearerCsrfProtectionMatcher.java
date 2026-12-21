package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.identity.service.ApiTokenService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * PAT Bearer 通道的 CSRF 豁免判定(/api/v1 REST 直连通道)。
 *
 * 依据(与 SecurityConfig 中 /mcp 豁免同口径):CSRF 防的是「浏览器隐式携带
 * Cookie 凭据」的跨站伪造;Bearer PAT 是调用方显式放进 Authorization 头的
 * 秘密,跨站页面拿不到也放不进去,不存在 CSRF 面。因此对携带「有效 PAT」的
 * 写请求豁免双提交校验,CLI/脚本直连不再需要 XSRF-TOKEN。
 *
 * 安全边界:仅「有效 PAT」豁免——无效/伪造令牌仍返回 true(维持 CSRF 校验,
 * 尽管认证过滤器对其 401 在前,CSRF 判定不影响最终响应);会话 Cookie 请求
 * 完全不受本 matcher 影响,浏览器链路的双提交防护保持原状。
 *
 * 返回 true=需要 CSRF 保护,与 CsrfFilter.requireCsrfProtectionMatcher 语义
 * 一致;使用时须与默认「非幂等方法」matcher 求交(GET 本就不校验)。
 */
public final class PatBearerCsrfProtectionMatcher implements RequestMatcher {

    /** PAT 过滤器已认证成功的请求属性;CSRF matcher 借此免二次查库。 */
    static final String PAT_AUTHENTICATED_ATTRIBUTE =
            PatBearerCsrfProtectionMatcher.class.getName() + ".AUTHENTICATED";

    private final ApiTokenService apiTokenService;

    public PatBearerCsrfProtectionMatcher(ApiTokenService apiTokenService) {
        this.apiTokenService = apiTokenService;
    }

    @Override
    public boolean matches(HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return true; // 非 Bearer 通道(如会话 Cookie):维持 CSRF 保护
        }
        String rawToken = authorization.substring("Bearer ".length()).trim();
        if (!rawToken.startsWith(ApiTokenService.TOKEN_PREFIX)) {
            return true; // JWT 轨道不经 /api/v1;陌生前缀维持保护
        }
        Boolean cached = (Boolean) request.getAttribute(PAT_AUTHENTICATED_ATTRIBUTE);
        if (cached != null) {
            return !cached;
        }
        // 与 ApiV1PatAuthenticationFilter 的认证顺序保证:该过滤器先于 CsrfFilter 执行,
        // 有效 PAT 请求到达此处时属性已置 true;无属性说明过滤器未放行(如 scope 拒绝已
        // 返回),或执行顺序变化——回退到显式认证一次,宁可持续保护也不放开。
        boolean validPat = apiTokenService.authenticate(rawToken).isPresent();
        request.setAttribute(PAT_AUTHENTICATED_ATTRIBUTE, validPat);
        return !validPat;
    }
}
