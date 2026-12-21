package com.mgdaas.whartonto.identity.oauth.config;

import com.mgdaas.whartonto.identity.oauth.service.OAuthSigningKeyService;
import com.mgdaas.whartonto.identity.security.SessionAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 内置 OAuth2 授权服务器(WHONTO-103,基于 Spring Authorization Server):
 * - /oauth2/**、/connect/**、/.well-known/** 由本链接管
 * - 浏览器会话由 SessionAuthenticationFilter 解析(复用控制台登录态);
 *   过滤器挂在 SecurityContextHolderFilter 之后、SAS 端点过滤器之前 —— 前者保证
 *   授权端点读到会话身份,后者避免被 DeferredContext 覆盖。SAS 将
 *   OAuth2AuthorizationRequest 存入 HttpSession,不能用 STATELESS
 * - 未登录访问授权端点:302 到前端 /oauth/consent(携带原查询,由前端引导登录后回来)
 * - 需要用户同意时:SAS consentPage 指向前端 /oauth/consent,前端同意后
 *   再 GET /oauth2/authorize(原始 query)即完成授权
 */
@Configuration
@EnableWebSecurity
public class OAuth2ServerConfig {

    private final OAuthServerProperties properties;
    private final SessionAuthenticationFilter sessionAuthenticationFilter;
    private final OAuthSigningKeyService signingKeyService;

    public OAuth2ServerConfig(OAuthServerProperties properties,
                              SessionAuthenticationFilter sessionAuthenticationFilter,
                              OAuthSigningKeyService signingKeyService) {
        this.properties = properties;
        this.sessionAuthenticationFilter = sessionAuthenticationFilter;
        this.signingKeyService = signingKeyService;
    }

    @Bean
    @Order(1)
    public SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
        RequestMatcher endpointsMatcher = authorizationServer.getEndpointsMatcher();

        http
                .securityMatcher(endpointsMatcher)
                .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers(endpointsMatcher))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                // relaxed 包装:失效 cookie 清掉放行走 302 consent/登录,而不是 401 JSON 死胡同
                .addFilterBefore(new OAuthSessionRelaxedFilter(sessionAuthenticationFilter), HeaderWriterFilter.class)
                .exceptionHandling(exception -> exception
                        .defaultAuthenticationEntryPointFor(
                                consentRedirectEntryPoint(),
                                endpointsMatcher))
                .apply(authorizationServer
                        .clientAuthentication(clientAuthentication -> clientAuthentication
                                .authenticationProviders(providers -> {
                                    providers.replaceAll(provider -> {
                                        if (provider instanceof org.springframework.security.oauth2.server.authorization.authentication.ClientSecretAuthenticationProvider clientSecretProvider) {
                                            // OAuth client secret 统一存 BCrypt 哈希(无前缀),
                                            // 不复用用户口令的 Argon2 编码器
                                            clientSecretProvider.setPasswordEncoder(
                                                    new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder());
                                        }
                                        return provider;
                                    });
                                }))
                        .authorizationEndpoint(endpoint -> endpoint.consentPage(
                                trimTrailingSlash(properties.getWebBaseUri()) + "/oauth/consent")));
        return http.build();
    }

    /**
     * 未登录 302 到前端授权页:前端检测无会话时先走登录,登录后回到本端点继续授权流程。
     * REST 客户端(无 cookie 的 /oauth2/token)不会触发该 entry point:
     * token 端点由 SAS 用 client 认证/PKCE 决定 401/400。
     */
    private AuthenticationEntryPoint consentRedirectEntryPoint() {
        return (request, response, authException) -> {
            StringBuilder query = new StringBuilder();
            request.getParameterMap().forEach((name, values) -> {
                for (String value : values) {
                    if (query.length() > 0) {
                        query.append('&');
                    }
                    query.append(java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8))
                            .append('=')
                            .append(java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8));
                }
            });
            String target = trimTrailingSlash(properties.getWebBaseUri()) + "/oauth/consent?"
                    + query;
            response.setStatus(HttpStatus.FOUND.value());
            response.setHeader("Location", target);
        };
    }

    @Bean
    public AuthorizationServerSettings authorizationServerSettings() {
        return AuthorizationServerSettings.builder()
                .issuer(properties.getIssuerUri())
                .build();
    }

    /** 供 McpJwtAuthenticator 使用的本机 JWT 校验器(RS256 公钥 + issuer 校验)。 */
    @Bean
    public JwtDecoder oauthJwtDecoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withPublicKey(signingKeyService.publicKey())
                .build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(properties.getIssuerUri()));
        return decoder;
    }

    /**
     * token 生成器链:JWT access token + 不透明 access token + refresh token。
     * 显式组合,保证授权码流程按客户端授权类型签发刷新令牌(轮换由
     * TokenSettings.reuseRefreshTokens(false) 关闭)。
     */
    @Bean
    public org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator<? extends org.springframework.security.oauth2.core.OAuth2Token> tokenGenerator(
            com.nimbusds.jose.jwk.source.JWKSource<com.nimbusds.jose.proc.SecurityContext> jwkSource) {
        org.springframework.security.oauth2.server.authorization.token.JwtGenerator jwtGenerator =
                new org.springframework.security.oauth2.server.authorization.token.JwtGenerator(
                        new org.springframework.security.oauth2.jwt.NimbusJwtEncoder(jwkSource));
        jwtGenerator.setJwtCustomizer(tokenCustomizer());
        return new org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator(
                jwtGenerator,
                new org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator(),
                new org.springframework.security.oauth2.server.authorization.token.OAuth2RefreshTokenGenerator());
    }

    /** JWT access token 定制:注入 client_id 与用户 security_version(吊销联动)。 */
    @Bean
    public org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer<org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext> tokenCustomizer() {
        return context -> {
            if (org.springframework.security.oauth2.server.authorization.OAuth2TokenType.ACCESS_TOKEN
                    .equals(context.getTokenType())) {
                context.getClaims().claim("client_id", context.getRegisteredClient().getClientId());
                Object principal = context.getPrincipal() == null
                        ? null : context.getPrincipal().getPrincipal();
                if (principal instanceof com.mgdaas.whartonto.identity.security.CurrentUser user) {
                    context.getClaims().claim("security_version", user.securityVersion());
                    if (user.username() != null) {
                        context.getClaims().claim("preferred_username", user.username());
                    }
                }
            }
        };
    }

    private static String trimTrailingSlash(String value) {
        return value == null ? "" : value.replaceAll("/$", "");
    }
}
