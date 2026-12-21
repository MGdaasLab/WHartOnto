package com.mgdaas.whartonto.identity.oauth.client;

import com.mgdaas.whartonto.identity.mapper.OAuthClientMapper;
import com.mgdaas.whartonto.identity.model.OAuthClient;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;

/**
 * SAS RegisteredClientRepository 的 MyBatis 实现(WHONTO-103)。
 * 存储约定:redirect_uris 换行分隔;scopes 空格分隔;grant_types 逗号分隔;
 * client_secret 以 {bcrypt} 前缀哈希列存储(public client 为 NULL)。
 * 仅返回 ENABLED 客户端:禁用即对授权服务器不可见,令牌端点立刻拒绝。
 */
@Component
public class JdbcRegisteredClientRepository implements RegisteredClientRepository {

    private final OAuthClientMapper clientMapper;

    public JdbcRegisteredClientRepository(OAuthClientMapper clientMapper) {
        this.clientMapper = clientMapper;
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        throw new UnsupportedOperationException(
                "Use OAuthClientAdminService to create/update clients; SAS runtime only reads");
    }

    /** 直接落库(供 OAuthClientAdminService 与测试使用):insert 或按 id 更新。 */
    public void saveInternal(com.mgdaas.whartonto.identity.model.OAuthClient client) {
        if (clientMapper.findById(client.getId()).isPresent()) {
            clientMapper.update(client);
        } else {
            clientMapper.insert(client);
        }
    }

    /** 测试辅助:由 RegisteredClient 直接落库。 */
    public void saveThrowingForTest(RegisteredClient registeredClient) {
        com.mgdaas.whartonto.identity.model.OAuthClient client = new com.mgdaas.whartonto.identity.model.OAuthClient();
        client.setId(UUID.fromString(registeredClient.getId()));
        client.setClientId(registeredClient.getClientId());
        client.setClientSecretHash(registeredClient.getClientSecret());
        client.setClientName(registeredClient.getClientName());
        client.setRedirectUris(String.join("\n", registeredClient.getRedirectUris()));
        client.setScopes(String.join(" ", registeredClient.getScopes()));
        client.setGrantTypes(registeredClient.getAuthorizationGrantTypes().stream()
                .map(AuthorizationGrantType::getValue).collect(java.util.stream.Collectors.joining(",")));
        client.setRequireProofKey(registeredClient.getClientSettings().isRequireProofKey());
        client.setRequireConsent(registeredClient.getClientSettings().isRequireAuthorizationConsent());
        client.setAccessTokenTtlSeconds((int) registeredClient.getTokenSettings()
                .getAccessTokenTimeToLive().toSeconds());
        client.setRefreshTokenTtlSeconds((int) registeredClient.getTokenSettings()
                .getRefreshTokenTimeToLive().toSeconds());
        client.setStatus("ENABLED");
        saveInternal(client);
    }

    @Override
    public RegisteredClient findById(String id) {
        return clientMapper.findById(java.util.UUID.fromString(id))
                .filter(client -> "ENABLED".equals(client.getStatus()))
                .map(JdbcRegisteredClientRepository::toRegisteredClient)
                .orElse(null);
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        return clientMapper.findByClientId(clientId)
                .filter(client -> "ENABLED".equals(client.getStatus()))
                .map(JdbcRegisteredClientRepository::toRegisteredClient)
                .orElse(null);
    }

    public static RegisteredClient toRegisteredClient(OAuthClient client) {
        RegisteredClient.Builder builder = RegisteredClient.withId(client.getId().toString())
                .clientId(client.getClientId())
                .clientName(client.getClientName())
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(client.isRequireProofKey())
                        .requireAuthorizationConsent(client.isRequireConsent())
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofSeconds(client.getAccessTokenTtlSeconds()))
                        .refreshTokenTimeToLive(Duration.ofSeconds(client.getRefreshTokenTtlSeconds()))
                        .reuseRefreshTokens(false)
                        .build());
        if (StringUtils.hasText(client.getClientSecretHash())) {
            builder.clientSecret(client.getClientSecretHash())
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST);
        } else {
            builder.clientAuthenticationMethod(ClientAuthenticationMethod.NONE);
        }
        Arrays.stream(client.getRedirectUris().split("\\r?\\n"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .forEach(builder::redirectUri);
        Arrays.stream(client.getScopes().split("\\s+"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .forEach(builder::scope);
        Arrays.stream(client.getGrantTypes().split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(JdbcRegisteredClientRepository::parseGrantType)
                .forEach(builder::authorizationGrantType);
        return builder.build();
    }

    private static AuthorizationGrantType parseGrantType(String value) {
        if (AuthorizationGrantType.AUTHORIZATION_CODE.getValue().equals(value)) {
            return AuthorizationGrantType.AUTHORIZATION_CODE;
        }
        if (AuthorizationGrantType.REFRESH_TOKEN.getValue().equals(value)) {
            return AuthorizationGrantType.REFRESH_TOKEN;
        }
        if (AuthorizationGrantType.CLIENT_CREDENTIALS.getValue().equals(value)) {
            return AuthorizationGrantType.CLIENT_CREDENTIALS;
        }
        return new AuthorizationGrantType(value);
    }
}
