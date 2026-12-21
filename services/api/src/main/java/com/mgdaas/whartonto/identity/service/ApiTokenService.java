package com.mgdaas.whartonto.identity.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.ApiTokenMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.ApiToken;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.oauth.service.OAuthScopeCatalog;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 个人访问令牌(PAT):面向 MCP 等外部 Agent 客户端的 Bearer 凭据。
 * 令牌形如 whonto_<43 位 url-safe base64>,仅创建时可见明文,库中只存 SHA-256 摘要。
 * scopes 为空格分隔文本(与 oauth_client.scopes 约定一致),创建时强制校验:
 * 非空、含 "mcp" 总开关、⊆ OAuthScopeCatalog。存量 NULL 行 = 受限零授权。
 */
@Service
public class ApiTokenService {
    public static final String TOKEN_PREFIX = "whonto_";
    public static final String MCP_MASTER_SCOPE = "mcp";
    private static final int TOKEN_RANDOM_BYTES = 32;

    private final ApiTokenMapper apiTokenMapper;
    private final UserAccountMapper userAccountMapper;
    private final AuthProperties authProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public ApiTokenService(ApiTokenMapper apiTokenMapper, UserAccountMapper userAccountMapper,
                           AuthProperties authProperties) {
        this.apiTokenMapper = apiTokenMapper;
        this.userAccountMapper = userAccountMapper;
        this.authProperties = authProperties;
    }

    @Transactional
    public CreatedToken create(UUID userId, String name, List<String> scopes) {
        if (name == null || name.isBlank()) {
            throw new AppException("API_TOKEN_NAME_REQUIRED", "Token name is required");
        }
        Set<String> normalized = validateScopes(scopes);
        byte[] random = new byte[TOKEN_RANDOM_BYTES];
        secureRandom.nextBytes(random);
        String rawToken = TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        ApiToken token = new ApiToken(
                UUID.randomUUID(),
                userId,
                name.trim(),
                sha256Hex(rawToken),
                String.join(" ", normalized),
                LocalDateTime.now(),
                null,
                null
        );
        apiTokenMapper.insert(token);
        return new CreatedToken(token.getId(), token.getName(), rawToken,
                List.copyOf(normalized), token.getCreatedAt());
    }

    /**
     * 创建校验:非空、含 "mcp" 总开关、全部在 OAuthScopeCatalog 内。
     * 返回去重保序集合。
     */
    private static Set<String> validateScopes(List<String> scopes) {
        if (scopes == null || scopes.isEmpty()) {
            throw new AppException("API_TOKEN_SCOPES_REQUIRED",
                    "At least one scope is required (including \"mcp\")");
        }
        Set<String> normalized = scopes.stream()
                .filter(scope -> scope != null && !scope.isBlank())
                .map(scope -> scope.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (normalized.isEmpty()) {
            throw new AppException("API_TOKEN_SCOPES_REQUIRED",
                    "At least one scope is required (including \"mcp\")");
        }
        if (!normalized.contains(MCP_MASTER_SCOPE)) {
            throw new AppException("API_TOKEN_SCOPE_INVALID",
                    "Scopes must include the \"mcp\" master scope");
        }
        for (String scope : normalized) {
            if (!OAuthScopeCatalog.contains(scope)) {
                throw new AppException("API_TOKEN_SCOPE_INVALID",
                        "Unknown scope: " + scope);
            }
        }
        return normalized;
    }

    /** 校验 Bearer 令牌并返回对应用户;不抛异常,无效返回 empty,由调用方决定响应。 */
    @Transactional
    public Optional<CurrentUser> authenticate(String rawToken) {
        if (rawToken == null || !rawToken.startsWith(TOKEN_PREFIX)) {
            return Optional.empty();
        }
        return apiTokenMapper.findActiveByTokenHash(sha256Hex(rawToken))
                .flatMap(token -> userAccountMapper.findActiveById(token.getUserId())
                        .map(user -> {
                            apiTokenMapper.touchLastUsed(token.getId());
                            return toCurrentUser(user, token.getScopes());
                        }));
    }

    /** 当前用户全部令牌(含已吊销),新创建在前;不含明文与哈希。 */
    @Transactional
    public List<TokenSummary> list(UUID userId) {
        return apiTokenMapper.findByUserId(userId).stream()
                .map(token -> new TokenSummary(
                        token.getId(),
                        token.getName(),
                        splitScopes(token.getScopes()),
                        token.getCreatedAt(),
                        token.getLastUsedAt(),
                        token.getRevokedAt()))
                .toList();
    }

    @Transactional
    public void revoke(UUID userId, UUID tokenId) {
        int revoked = apiTokenMapper.revoke(tokenId, userId);
        if (revoked == 0) {
            throw new AppException("API_TOKEN_NOT_FOUND", "Token not found or already revoked");
        }
    }

    /** NULL(存量行)→ 空集合 = 受限零授权;否则按空白拆分。 */
    private static List<String> splitScopes(String scopes) {
        if (scopes == null || scopes.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(scopes.trim().split("\\s+"))
                .filter(scope -> !scope.isEmpty())
                .toList();
    }

    private CurrentUser toCurrentUser(UserAccount user, String scopes) {
        Set<String> tokenScopes = scopes == null
                ? Set.of()
                : java.util.Set.copyOf(splitScopes(scopes));
        return new CurrentUser(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getEmail(),
                user.getSecurityVersion(),
                authProperties.getStrategy(),
                tokenScopes
        );
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public record CreatedToken(UUID id, String name, String token, List<String> scopes,
                               LocalDateTime createdAt) {
    }

    public record TokenSummary(UUID id, String name, List<String> scopes, LocalDateTime createdAt,
                               LocalDateTime lastUsedAt, LocalDateTime revokedAt) {
    }
}
