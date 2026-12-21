package com.mgdaas.whartonto.mcp;

import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * MCP OAuth 2.1 访问令牌(JWT)验证(WHONTO-103 起面向内置授权服务器):
 * 校验本机签发的 access token 签名与 issuer,并将 sub(user_account.id)映射为平台用户。
 * 吊销联动:
 * - security_version 与库中当前值不一致(用户被吊销/改密)即无效;
 * - 令牌哈希必须仍存在于 oauth_authorization(用户撤销授权/管理员禁用应用/显式
 *   revoke 都会删除该行),实现"撤销立即生效"而非等 JWT 自然过期。
 */
@Component
public class McpJwtAuthenticator {
    private final JwtDecoder jwtDecoder;
    private final UserAccountMapper userAccountMapper;
    private final OAuthAuthorizationMapper authorizationMapper;
    private final AuthProperties authProperties;

    public McpJwtAuthenticator(
            UserAccountMapper userAccountMapper,
            OAuthAuthorizationMapper authorizationMapper,
            AuthProperties authProperties,
            JwtDecoder oauthJwtDecoder) {
        this.userAccountMapper = userAccountMapper;
        this.authorizationMapper = authorizationMapper;
        this.authProperties = authProperties;
        this.jwtDecoder = oauthJwtDecoder;
    }

    public boolean isEnabled() {
        return jwtDecoder != null;
    }

    /** 验签 + 映射;任何失败返回 empty(由过滤器决定 401 细节)。 */
    public Optional<CurrentUser> authenticate(String rawJwt) {
        if (jwtDecoder == null || rawJwt == null || rawJwt.isBlank()) {
            return Optional.empty();
        }
        try {
            Jwt jwt = jwtDecoder.decode(rawJwt);
            String subject = requireText(jwt.getSubject(), "sub");
            Integer tokenSecurityVersion = jwt.getClaimAsString("security_version") == null
                    ? null
                    : Integer.valueOf(jwt.getClaimAsString("security_version"));
            java.util.Set<String> tokenScopes = parseScopes(jwt.getClaim("scope"));
            Optional<CurrentUser> user = userAccountMapper.findActiveById(UUID.fromString(subject))
                    .filter(account -> tokenSecurityVersion == null
                            || account.getSecurityVersion() == tokenSecurityVersion)
                    .map(account -> withScopes(toCurrentUser(account), tokenScopes));
            // 授权记录回查:令牌被撤销(授权删除/应用禁用/RFC 7009 revoke)后立即失效
            if (user.isPresent() && !tokenStillAuthorized(rawJwt, subject)) {
                return Optional.empty();
            }
            return user;
        } catch (JwtException | IllegalArgumentException exception) {
            // 验签失败/过期/格式错误/用户不存在统一视为未认证
            return Optional.empty();
        }
    }

    private static CurrentUser withScopes(CurrentUser user, java.util.Set<String> scopes) {
        return new CurrentUser(user.id(), user.username(), user.displayName(), user.email(),
                user.securityVersion(), user.authStrategy(), scopes);
    }

    /** scope claim 可能是空格分隔字符串或 JSON 数组;无 claim 返回 null(不做 scope 门禁)。 */
    private static java.util.Set<String> parseScopes(Object scopeClaim) {
        if (scopeClaim == null) {
            return null;
        }
        if (scopeClaim instanceof java.util.Collection<?> collection) {
            return collection.stream()
                    .map(String::valueOf)
                    .filter(value -> !value.isBlank())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
        }
        String text = String.valueOf(scopeClaim);
        if (text.isBlank()) {
            return null;
        }
        return java.util.Arrays.stream(text.trim().split("[\\s+,]"))
                .filter(value -> !value.isEmpty())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** 该令牌哈希仍存在于 oauth_authorization.access_token_value_hash。 */
    private boolean tokenStillAuthorized(String rawJwt, String principalName) {
        String tokenHash = ApiTokenService.sha256Hex(rawJwt);
        return authorizationMapper.findByTokenHash(tokenHash)
                .map(row -> String.valueOf(
                        row.containsKey("principal_name") ? row.get("principal_name") : row.get("PRINCIPAL_NAME")))
                .filter(principalName::equals)
                .isPresent();
    }

    private CurrentUser toCurrentUser(UserAccount user) {
        return new CurrentUser(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getEmail(),
                user.getSecurityVersion(),
                authProperties.getStrategy()
        );
    }

    private String requireText(String value, String claim) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("JWT claim missing: " + claim);
        }
        return value;
    }
}
