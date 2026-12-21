package com.mgdaas.whartonto.identity.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.mapper.OAuthClientMapper;
import com.mgdaas.whartonto.identity.mapper.OAuthConsentMapper;
import com.mgdaas.whartonto.identity.model.OAuthClient;
import com.mgdaas.whartonto.identity.oauth.service.OAuthScopeCatalog;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * OAuth 客户端(第三方应用)管理(WHONTO-103):
 * client_id 前缀 whoc_;secret 前缀 whocs_,明文仅创建/轮换响应返回一次,库中 BCrypt(无前缀)。
 * 禁用联动清空该 client 的全部授权与同意(令牌立即失效)。
 */
@Service
public class OAuthClientAdminService {

    private static final Set<String> ALLOWED_GRANT_TYPES = Set.of(
            "authorization_code", "refresh_token", "client_credentials");

    private final OAuthClientMapper clientMapper;
    private final OAuthAuthorizationMapper authorizationMapper;
    private final OAuthConsentMapper consentMapper;
    private final AuditEventService auditEventService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom secureRandom = new SecureRandom();

    public OAuthClientAdminService(OAuthClientMapper clientMapper,
                                   OAuthAuthorizationMapper authorizationMapper,
                                   OAuthConsentMapper consentMapper,
                                   AuditEventService auditEventService) {
        this.clientMapper = clientMapper;
        this.authorizationMapper = authorizationMapper;
        this.consentMapper = consentMapper;
        this.auditEventService = auditEventService;
    }

    @Transactional(readOnly = true)
    public List<OAuthClientSummary> list() {
        List<OAuthClientSummary> summaries = new ArrayList<>();
        for (OAuthClient client : clientMapper.findAll()) {
            summaries.add(OAuthClientSummary.from(client));
        }
        return summaries;
    }

    @Transactional
    public CreatedClient create(UUID actorId, CreateClientCommand command) {
        validate(command.scopes(), command.grantTypes(), command.redirectUris());
        OAuthClient client = new OAuthClient();
        client.setId(UUID.randomUUID());
        client.setClientId("whoc_" + randomToken(8));
        client.setClientName(command.clientName().trim());
        client.setRedirectUris(String.join("\n", command.redirectUris()));
        client.setScopes(String.join(" ", command.scopes()));
        client.setGrantTypes(String.join(",", command.grantTypes()));
        client.setRequireProofKey(command.requireProofKey());
        client.setRequireConsent(command.requireConsent());
        client.setAccessTokenTtlSeconds(command.accessTokenTtlSeconds());
        client.setRefreshTokenTtlSeconds(command.refreshTokenTtlSeconds());
        client.setStatus("ENABLED");
        client.setCreatedBy(actorId);
        String plainSecret = null;
        if (command.confidential()) {
            plainSecret = "whocs_" + randomToken(24);
            client.setClientSecretHash(passwordEncoder.encode(plainSecret));
        }
        clientMapper.insert(client);
        auditEventService.record(null, actorId, "OAUTH_CLIENT_CREATED",
                "OAUTH_CLIENT", client.getClientId(), "{\"confidential\":" + command.confidential() + "}");
        return new CreatedClient(OAuthClientSummary.from(client), plainSecret);
    }

    @Transactional
    public OAuthClientSummary update(UUID actorId, UUID id, CreateClientCommand command) {
        OAuthClient existing = requireClient(id);
        validate(command.scopes(), command.grantTypes(), command.redirectUris());
        existing.setClientName(command.clientName().trim());
        existing.setRedirectUris(String.join("\n", command.redirectUris()));
        existing.setScopes(String.join(" ", command.scopes()));
        existing.setGrantTypes(String.join(",", command.grantTypes()));
        existing.setRequireProofKey(command.requireProofKey());
        existing.setRequireConsent(command.requireConsent());
        existing.setAccessTokenTtlSeconds(command.accessTokenTtlSeconds());
        existing.setRefreshTokenTtlSeconds(command.refreshTokenTtlSeconds());
        clientMapper.update(existing);
        auditEventService.record(null, actorId, "OAUTH_CLIENT_UPDATED",
                "OAUTH_CLIENT", existing.getClientId(), "{}");
        return OAuthClientSummary.from(existing);
    }

    /** 轮换 secret:仅 confidential client;旧 secret 立即失效。 */
    @Transactional
    public RotatedSecret rotateSecret(UUID actorId, UUID id) {
        OAuthClient existing = requireClient(id);
        if (existing.getClientSecretHash() == null) {
            throw new AppException("OAUTH_CLIENT_NOT_CONFIDENTIAL",
                    "Public clients have no secret to rotate");
        }
        String plainSecret = "whocs_" + randomToken(24);
        clientMapper.updateSecret(id, passwordEncoder.encode(plainSecret));
        auditEventService.record(null, actorId, "OAUTH_CLIENT_SECRET_ROTATED",
                "OAUTH_CLIENT", existing.getClientId(), "{}");
        return new RotatedSecret(existing.getClientId(), plainSecret);
    }

    @Transactional
    public OAuthClientSummary updateStatus(UUID actorId, UUID id, String status) {
        if (!"ENABLED".equals(status) && !"DISABLED".equals(status)) {
            throw new AppException("OAUTH_CLIENT_STATUS_INVALID", "Status must be ENABLED or DISABLED");
        }
        OAuthClient existing = requireClient(id);
        clientMapper.updateStatus(id, status);
        if ("DISABLED".equals(status)) {
            authorizationMapper.deleteByClient(id);
            consentMapper.deleteByClient(id);
        }
        auditEventService.record(null, actorId, "OAUTH_CLIENT_STATUS_CHANGED",
                "OAUTH_CLIENT", existing.getClientId(), "{\"status\":\"" + status + "\"}");
        existing.setStatus(status);
        return OAuthClientSummary.from(existing);
    }

    private OAuthClient requireClient(UUID id) {
        return clientMapper.findById(id)
                .orElseThrow(() -> new AppException("OAUTH_CLIENT_NOT_FOUND", "OAuth client not found"));
    }

    private void validate(Set<String> scopes, Set<String> grantTypes, List<String> redirectUris) {
        if (scopes == null || scopes.isEmpty() || !OAuthScopeCatalog.names().containsAll(scopes)) {
            throw new AppException("OAUTH_SCOPES_INVALID", "Scopes must be a non-empty subset of the scope catalog");
        }
        if (grantTypes == null || grantTypes.isEmpty() || !ALLOWED_GRANT_TYPES.containsAll(grantTypes)) {
            throw new AppException("OAUTH_GRANT_TYPES_INVALID",
                    "Grant types must be a non-empty subset of authorization_code/refresh_token/client_credentials");
        }
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new AppException("OAUTH_REDIRECT_URIS_REQUIRED", "At least one redirect URI is required");
        }
        for (String uri : redirectUris) {
            try {
                if (!"http".equalsIgnoreCase(java.net.URI.create(uri.trim()).getScheme())
                        && !"https".equalsIgnoreCase(java.net.URI.create(uri.trim()).getScheme())) {
                    throw new IllegalArgumentException("not http(s)");
                }
            } catch (IllegalArgumentException exception) {
                throw new AppException("OAUTH_REDIRECT_URI_INVALID", "Redirect URI must be an http(s) URL: " + uri);
            }
        }
    }

    private String randomToken(int byteCount) {
        byte[] random = new byte[byteCount];
        secureRandom.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    public record CreateClientCommand(
            String clientName,
            boolean confidential,
            List<String> redirectUris,
            Set<String> scopes,
            Set<String> grantTypes,
            boolean requireProofKey,
            boolean requireConsent,
            int accessTokenTtlSeconds,
            int refreshTokenTtlSeconds) {
    }

    /** 客户端视图:不暴露 secret 哈希。 */
    public record OAuthClientSummary(
            UUID id,
            String clientId,
            String clientName,
            boolean confidential,
            List<String> redirectUris,
            Set<String> scopes,
            Set<String> grantTypes,
            boolean requireProofKey,
            boolean requireConsent,
            int accessTokenTtlSeconds,
            int refreshTokenTtlSeconds,
            String status) {

        static OAuthClientSummary from(OAuthClient client) {
            return new OAuthClientSummary(
                    client.getId(),
                    client.getClientId(),
                    client.getClientName(),
                    client.getClientSecretHash() != null,
                    client.getRedirectUris().isBlank() ? List.of()
                            : List.of(client.getRedirectUris().split("\\r?\\n")),
                    client.getScopes().isBlank() ? Set.of() : Set.of(client.getScopes().split("\\s+")),
                    client.getGrantTypes().isBlank() ? Set.of() : Set.of(client.getGrantTypes().split(",")),
                    client.isRequireProofKey(),
                    client.isRequireConsent(),
                    client.getAccessTokenTtlSeconds(),
                    client.getRefreshTokenTtlSeconds(),
                    client.getStatus());
        }
    }

    public record CreatedClient(OAuthClientSummary client, String clientSecret) {
    }

    public record RotatedSecret(String clientId, String clientSecret) {
    }
}
