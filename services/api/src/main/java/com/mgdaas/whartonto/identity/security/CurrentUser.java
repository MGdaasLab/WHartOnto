package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;

import java.security.Principal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 当前用户主体。实现 Principal 以便直接充当 Spring Authorization Server 的
 * Authentication.principal:principalName 约定为 user_account.id 的 UUID 字符串,
 * oauth_authorization.principal_name 与 JWT sub 均使用该值。
 *
 * tokenScopes:凭证携带的 scope 集合(OAuth access token、PAT);null 表示
 * 凭证路径不做 scope 门禁(会话登录等本机路径)。空集合表示受限零授权:
 * 任何需要 scope 的 MCP 工具都会被拒绝(存量无 scope PAT 即此语义)。
 */
public record CurrentUser(
        UUID id,
        String username,
        String displayName,
        String email,
        int securityVersion,
        AuthStrategyType authStrategy,
        Set<String> tokenScopes
) implements Principal {

    public CurrentUser(UUID id, String username, String displayName, String email, int securityVersion) {
        this(id, username, displayName, email, securityVersion, AuthStrategyType.LOCAL, null);
    }

    public CurrentUser(UUID id, String username, String displayName, String email, int securityVersion,
                       AuthStrategyType authStrategy) {
        this(id, username, displayName, email, securityVersion, authStrategy, null);
    }

    /** token 未声明 scope 集合(会话登录)时不做 scope 门禁;空集合=受限零授权。 */
    public boolean isScopeConstrained() {
        return tokenScopes != null;
    }

    public boolean hasTokenScope(String scope) {
        return tokenScopes != null && tokenScopes.contains(scope);
    }

    public Optional<Set<String>> maybeTokenScopes() {
        return Optional.ofNullable(tokenScopes);
    }

    @Override
    public String getName() {
        return id == null ? null : id.toString();
    }
}
