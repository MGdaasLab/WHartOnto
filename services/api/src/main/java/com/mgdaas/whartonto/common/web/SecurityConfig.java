package com.mgdaas.whartonto.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.security.ApiV1PatAuthenticationFilter;
import com.mgdaas.whartonto.identity.security.CsrfCookieFilter;
import com.mgdaas.whartonto.identity.security.CsrfHintAccessDeniedHandler;
import com.mgdaas.whartonto.identity.security.JsonAuthenticationEntryPoint;
import com.mgdaas.whartonto.identity.security.PatBearerCsrfProtectionMatcher;
import com.mgdaas.whartonto.identity.security.SessionAuthenticationFilter;
import com.mgdaas.whartonto.identity.security.SpaCsrfTokenRequestHandler;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import com.mgdaas.whartonto.mcp.McpBearerAuthFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    private final SessionAuthenticationFilter sessionAuthenticationFilter;
    private final JsonAuthenticationEntryPoint authenticationEntryPoint;
    private final McpBearerAuthFilter mcpBearerAuthFilter;
    private final ApiV1PatAuthenticationFilter apiV1PatAuthenticationFilter;
    private final ApiTokenService apiTokenService;
    private final ObjectMapper objectMapper;

    public SecurityConfig(
            SessionAuthenticationFilter sessionAuthenticationFilter,
            JsonAuthenticationEntryPoint authenticationEntryPoint,
            McpBearerAuthFilter mcpBearerAuthFilter,
            ApiV1PatAuthenticationFilter apiV1PatAuthenticationFilter,
            ApiTokenService apiTokenService,
            ObjectMapper objectMapper
    ) {
        this.sessionAuthenticationFilter = sessionAuthenticationFilter;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.mcpBearerAuthFilter = mcpBearerAuthFilter;
        this.apiV1PatAuthenticationFilter = apiV1PatAuthenticationFilter;
        this.apiTokenService = apiTokenService;
        this.objectMapper = objectMapper;
    }

    @Bean
    public FilterRegistrationBean<SessionAuthenticationFilter> sessionAuthenticationFilterRegistration(
            SessionAuthenticationFilter filter
    ) {
        FilterRegistrationBean<SessionAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookiePath("/");
        http.csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepository)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                        // Cookie sessions are resolved on every request, not newly authenticated each time.
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        // PAT Bearer 通道(显式凭据,非 Cookie,无 CSRF 面)豁免双提交:
                        // 仅携带有效 whonto_ PAT 的请求放行;与默认「非幂等方法」matcher 求交,
                        // 保持 GET/HEAD/TRACE/OPTIONS 本就不校验的语义不变,浏览器会话防护不变
                        .requireCsrfProtectionMatcher(new AndRequestMatcher(
                                CsrfFilter.DEFAULT_CSRF_MATCHER,
                                new PatBearerCsrfProtectionMatcher(apiTokenService)))
                        .ignoringRequestMatchers(
                                // MCP 端点使用 Bearer PAT 认证,非 Cookie 会话,无 CSRF 面
                                new AntPathRequestMatcher("/mcp"),
                                new AntPathRequestMatcher("/mcp/**")))
                .httpBasic(httpBasic -> httpBasic.disable())
                .formLogin(formLogin -> formLogin.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception
                        // CSRF 拒绝给出业务封套提示(errorCode=CSRF_TOKEN_REQUIRED)而非裸 403
                        .accessDeniedHandler(new CsrfHintAccessDeniedHandler(
                                new AccessDeniedHandlerImpl(),
                                objectMapper))
                        .defaultAuthenticationEntryPointFor(
                                authenticationEntryPoint, AnyRequestMatcher.INSTANCE))
                .authorizeHttpRequests(registry -> registry
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                "/actuator/health/**",
                                "/actuator/info",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/api/v1/system/ping",
                                "/api/v1/auth/config"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/session").permitAll()
                        .requestMatchers(
                                HttpMethod.GET,
                                "/.well-known/oauth-protected-resource").permitAll()
                        // /oauth2/** 与 /.well-known/oauth-authorization-server 由内置授权服务器
                        // 的独立 SecurityFilterChain(OAuth2ServerConfig, Order 1)接管
                        // /mcp 整体 authenticated;匿名 catalog 请求(initialize/tools/list)由
                        // McpBearerAuthFilter 在过滤器层判定 body 后以 ANONYMOUS_CATALOG 身份放行
                        .requestMatchers("/mcp", "/mcp/**").authenticated()
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(sessionAuthenticationFilter, CsrfFilter.class)
                .addFilterBefore(mcpBearerAuthFilter, CsrfFilter.class)
                // PAT 直连 /api/v1(CLI/脚本通道):挂在会话过滤器之前,PAT 优先于 cookie
                .addFilterBefore(apiV1PatAuthenticationFilter, SessionAuthenticationFilter.class)
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class);
        return http.build();
    }
}
