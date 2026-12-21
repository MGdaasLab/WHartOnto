package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.mapper.OAuthClientMapper;
import com.mgdaas.whartonto.identity.mapper.OAuthConsentMapper;
import com.mgdaas.whartonto.identity.model.OAuthClient;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 用户已授权应用管理(WHONTO-103):查看/撤销自己授予第三方应用的访问;
 * 撤销同时删除该 (用户, client) 的令牌与"记住授权"记录,refresh token 随即失效。
 */
@RestController
@RequestMapping("/api/v1/me/oauth/authorizations")
public class OAuthAuthorizationController {

    private final OAuthAuthorizationMapper authorizationMapper;
    private final OAuthConsentMapper consentMapper;
    private final OAuthClientMapper clientMapper;
    private final AuditEventService auditEventService;

    public OAuthAuthorizationController(OAuthAuthorizationMapper authorizationMapper,
                                        OAuthConsentMapper consentMapper,
                                        OAuthClientMapper clientMapper,
                                        AuditEventService auditEventService) {
        this.authorizationMapper = authorizationMapper;
        this.consentMapper = consentMapper;
        this.clientMapper = clientMapper;
        this.auditEventService = auditEventService;
    }

    public record AuthorizationSummary(
            String clientId,
            String clientName,
            List<String> scopes,
            LocalDateTime authorizedAt,
            LocalDateTime lastTokenIssuedAt) {
    }

    @GetMapping
    public ApiResponse<List<AuthorizationSummary>> list() {
        String principal = CurrentUserContext.requireUserId().toString();
        List<AuthorizationSummary> result = new ArrayList<>();

        Set<String> scopeUnion = new TreeSet<>();
        for (Map<String, Object> row : consentMapper.findByPrincipal(principal)) {
            String clientId = clientMapper.findById(
                            UUID.fromString(String.valueOf(row.get("registered_client_id"))))
                    .map(OAuthClient::getClientId).orElse(null);
            if (clientId == null) {
                continue;
            }
            String authorities = String.valueOf(row.get("authorities"));
            scopeUnion.clear();
            for (String authority : authorities.split(",")) {
                String trimmed = authority.trim();
                if (trimmed.startsWith("SCOPE_")) {
                    scopeUnion.add(trimmed.substring("SCOPE_".length()));
                }
            }
            LocalDateTime authorizedAt = toLocalDateTime(row.get("created_at"));
            LocalDateTime lastIssued = authorizationMapper.findByClientAndPrincipal(
                            UUID.fromString(String.valueOf(row.get("registered_client_id"))), principal).stream()
                    .map(row2 -> toLocalDateTime(row2.get("updated_at")))
                    .filter(java.util.Objects::nonNull)
                    .max(LocalDateTime::compareTo)
                    .orElse(null);
            result.add(new AuthorizationSummary(
                    clientId,
                    clientMapper.findById(UUID.fromString(String.valueOf(row.get("registered_client_id"))))
                            .map(OAuthClient::getClientName).orElse(clientId),
                    List.copyOf(scopeUnion),
                    authorizedAt,
                    lastIssued));
        }
        // 仅保留存在授权记录或同意记录的 client(有令牌在飞或会被免 consent 续签)
        return ApiResponse.ok(result);
    }

    @DeleteMapping("/{clientId}")
    public ApiResponse<Void> revoke(@PathVariable String clientId) {
        UUID userId = CurrentUserContext.requireUserId();
        OAuthClient client = clientMapper.findByClientId(clientId)
                .orElseThrow(() -> new AppException("OAUTH_CLIENT_NOT_FOUND", "OAuth client not found"));
        authorizationMapper.deleteByClientAndPrincipal(client.getId(), userId.toString());
        consentMapper.deleteById(client.getId(), userId.toString());
        auditEventService.record(null, userId, "OAUTH_AUTHORIZATION_REVOKED",
                "OAUTH_CLIENT", clientId, "{}");
        return ApiResponse.ok(null);
    }

    private static LocalDateTime toLocalDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime;
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (value instanceof java.time.OffsetDateTime offsetDateTime) {
            return offsetDateTime.toLocalDateTime();
        }
        return null;
    }
}
