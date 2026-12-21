package com.mgdaas.whartonto.identity.oauth.client;

import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.oauth.service.JacksonOAuth2Mapper;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * SAS OAuth2AuthorizationService 的 MyBatis 实现(WHONTO-103)。
 * 凭据值(access/refresh/code)仅存 SHA-256 hex;attributes/metadata 以 JSON 文本存储;
 * save 语义:按 id 已存在则整行更新(insert-or-update)。
 * 注:凭据哈希不可逆,findByToken 命中后以哈希值作为 token value 重建对象——
 * SAS 令牌端点仅比较等值,不要求原始凭据,哈希等值比较同样安全且避免明文落库。
 */
@Component
public class JdbcOAuth2AuthorizationService implements OAuth2AuthorizationService {

    private final OAuthAuthorizationMapper mapper;
    private final RegisteredClientRepository clientRepository;
    private final JacksonOAuth2Mapper jsonMapper;

    public JdbcOAuth2AuthorizationService(OAuthAuthorizationMapper mapper,
                                          RegisteredClientRepository clientRepository,
                                          JacksonOAuth2Mapper jsonMapper) {
        this.mapper = mapper;
        this.clientRepository = clientRepository;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        Map<String, Object> row = toRow(authorization);
        if (mapper.findById(authorization.getId()).isPresent()) {
            mapper.update(row);
        } else {
            mapper.insert(row);
        }
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        mapper.deleteById(authorization.getId());
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return mapper.findById(id)
                .flatMap(this::fromRow)
                .orElse(null);
    }

    @Override
    public OAuth2Authorization findByToken(String token, org.springframework.security.oauth2.server.authorization.OAuth2TokenType tokenType) {
        if (token == null) {
            return null;
        }
        return mapper.findByTokenHash(ApiTokenService.sha256Hex(token))
                .flatMap(this::fromRow)
                .orElse(null);
    }

    private Map<String, Object> toRow(OAuth2Authorization authorization) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", authorization.getId());
        row.put("registeredClientId", UUID.fromString(authorization.getRegisteredClientId()));
        row.put("principalName", authorization.getPrincipalName());
        row.put("authorizationGrantType", authorization.getAuthorizationGrantType() == null
                ? null : authorization.getAuthorizationGrantType().getValue());
        row.put("authorizedScopes", authorization.getAuthorizedScopes().isEmpty()
                ? null : String.join(" ", authorization.getAuthorizedScopes()));
        row.put("attributes", authorization.getAttributes().isEmpty()
                ? null : jsonMapper.write(authorization.getAttributes()));
        Object state = authorization.getAttribute("state");
        row.put("state", state == null ? null : String.valueOf(state));

        OAuth2Authorization.Token<OAuth2AuthorizationCode> code = authorization.getToken(OAuth2AuthorizationCode.class);
        fillToken(row, "authorizationCode", code);
        fillToken(row, "accessToken", authorization.getToken(OAuth2AccessToken.class));
        fillToken(row, "refreshToken", authorization.getToken(OAuth2RefreshToken.class));
        return row;
    }

    private void fillToken(Map<String, Object> row, String columnPrefix, OAuth2Authorization.Token<?> token) {
        if (token == null) {
            row.put(columnPrefix + "ValueHash", null);
            row.put(columnPrefix + "IssuedAt", null);
            row.put(columnPrefix + "ExpiresAt", null);
            row.put(columnPrefix + "Metadata", null);
            return;
        }
        row.put(columnPrefix + "ValueHash",
                ApiTokenService.sha256Hex(token.getToken().getTokenValue()));
        row.put(columnPrefix + "IssuedAt", toLocalDateTime(token.getToken().getIssuedAt()));
        row.put(columnPrefix + "ExpiresAt", toLocalDateTime(token.getToken().getExpiresAt()));
        row.put(columnPrefix + "Metadata", token.getMetadata().isEmpty()
                ? null : jsonMapper.write(token.getMetadata()));
    }

    private Optional<OAuth2Authorization> fromRow(Map<String, Object> row) {
        RegisteredClient client = clientRepository.findById(column(row, "registered_client_id"));
        if (client == null) {
            return Optional.empty();
        }
        OAuth2Authorization.Builder builder = OAuth2Authorization.withRegisteredClient(client)
                .id(column(row, "id"))
                .principalName(column(row, "principal_name"))
                .authorizationGrantType(new AuthorizationGrantType(column(row, "authorization_grant_type")));
        String scopes = nullableColumn(row, "authorized_scopes");
        if (scopes != null && !scopes.isBlank()) {
            builder.authorizedScopes(Set.of(scopes.split("\\s+")));
        }
        jsonMapper.read(nullableColumn(row, "attributes")).forEach(builder::attribute);

        String codeHash = nullableColumn(row, "authorization_code_value_hash");
        if (codeHash != null) {
            builder.token(new OAuth2AuthorizationCode(
                    codeHash,
                    toInstant(row.get("authorization_code_issued_at")),
                    toInstant(row.get("authorization_code_expires_at"))));
        }
        String accessHash = nullableColumn(row, "access_token_value_hash");
        if (accessHash != null) {
            builder.accessToken(new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER,
                    accessHash,
                    toInstant(row.get("access_token_issued_at")),
                    toInstant(row.get("access_token_expires_at"))));
        }
        String refreshHash = nullableColumn(row, "refresh_token_value_hash");
        if (refreshHash != null) {
            builder.refreshToken(new OAuth2RefreshToken(
                    refreshHash,
                    toInstant(row.get("refresh_token_issued_at")),
                    toInstant(row.get("refresh_token_expires_at"))));
        }
        return Optional.of(builder.build());
    }

    /** map-underscore-to-camel-case 对 resultType=map 不生效,统一取下划线列名并容忍大小写差异。 */
    private static String column(Map<String, Object> row, String name) {
        Object value = row.containsKey(name) ? row.get(name)
                : row.get(name.toUpperCase());
        if (value == null) {
            throw new IllegalArgumentException("Missing column: " + name);
        }
        return String.valueOf(value);
    }

    private static String nullableColumn(Map<String, Object> row, String name) {
        Object value = row.containsKey(name) ? row.get(name) : row.get(name.toUpperCase());
        return value == null ? null : String.valueOf(value);
    }

    private static LocalDateTime toLocalDateTime(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    private static Instant toInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.atZone(ZoneId.systemDefault()).toInstant();
        }
        if (value instanceof java.time.OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalArgumentException("Unsupported timestamp type: " + value.getClass());
    }
}
