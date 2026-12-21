package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.mapper.OAuthClientMapper;
import com.mgdaas.whartonto.identity.model.OAuthClient;
import com.mgdaas.whartonto.identity.oauth.service.JacksonOAuth2Mapper;
import com.mgdaas.whartonto.identity.oauth.service.OAuthScopeCatalog;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * OAuth consent 交互接口(WHONTO-103):
 * 前端 /oauth/consent 页面拉取待授权应用信息,并把同意/拒绝决策回传;
 * 同意落库 OAuth2AuthorizationConsent("记住授权"),之后 SAS 侧不再弹出 consent。
 */
@RestController
@RequestMapping("/api/v1/oauth/consent")
public class OAuthConsentController {

    /** decide 入参允许透传回 /oauth2/authorize 的白名单参数。 */
    private static final Set<String> AUTHORIZE_QUERY_WHITELIST = Set.of(
            "response_type", "client_id", "redirect_uri", "scope", "state", "nonce",
            "code_challenge", "code_challenge_method");

    private final OAuthClientMapper clientMapper;
    private final OAuthAuthorizationMapper authorizationMapper;
    private final OAuth2AuthorizationConsentService consentService;
    private final JacksonOAuth2Mapper jsonMapper;
    private final AuditEventService auditEventService;

    public OAuthConsentController(OAuthClientMapper clientMapper,
                                  OAuthAuthorizationMapper authorizationMapper,
                                  OAuth2AuthorizationConsentService consentService,
                                  JacksonOAuth2Mapper jsonMapper,
                                  AuditEventService auditEventService) {
        this.clientMapper = clientMapper;
        this.authorizationMapper = authorizationMapper;
        this.consentService = consentService;
        this.jsonMapper = jsonMapper;
        this.auditEventService = auditEventService;
    }

    /** consent 页信息:应用名、回调域名、客户端开通的全部 scopes(请求的预勾选)、继续流程 URI。 */
    @GetMapping
    public ApiResponse<ConsentInfoResponse> consentInfo(
            @RequestParam("client_id") String clientId,
            @RequestParam(value = "scope", required = false, defaultValue = "") String scope,
            @RequestParam(value = "query", required = false) String query) {
        CurrentUserContext.requireCurrent();
        OAuthClient client = requireEnabledClient(clientId);

        Set<String> requested = parseScopes(scope);
        Set<String> clientScopes = parseScopes(client.getScopes());
        if (!clientScopes.containsAll(requested)) {
            throw new AppException("OAUTH_SCOPE_NOT_ALLOWED",
                    "Scope is not allowed for this client: "
                            + requested.stream().filter(name -> !clientScopes.contains(name)).toList());
        }
        // 展示客户端开通的全部 scope,请求到的预勾选,由用户决定授予哪些
        List<ScopeEntry> scopes = new ArrayList<>();
        for (String name : clientScopes) {
            scopes.add(new ScopeEntry(name, OAuthScopeCatalog.labelOf(name), requested.contains(name)));
        }
        String redirectHost = "本地应用";
        try {
            String first = client.getRedirectUris().split("\\r?\\n", 2)[0].trim();
            redirectHost = URI.create(first).getHost();
        } catch (Exception ignored) {
            // 保底展示
        }
        return ApiResponse.ok(new ConsentInfoResponse(
                client.getClientId(),
                client.getClientName(),
                redirectHost,
                scopes,
                isAlreadyConsented(client, scope),
                continueUriFrom(query)));
    }

    /** 由原始 authorize 查询串推导继续 URI(白名单过滤);缺省时回退基础 authorize 路径。 */
    private static String continueUriFrom(String query) {
        if (query == null || query.isBlank()) {
            return "/oauth2/authorize";
        }
        try {
            return toAuthorizeUri(sanitizeQuery(query));
        } catch (AppException exception) {
            return "/oauth2/authorize";
        }
    }

    /** 同意/拒绝决策:按用户勾选的 scope 子集授权(重写 authorize 的 scope 参数后继续);
     *  拒绝返回带 error=access_denied 的回调。 */
    @PostMapping("/decide")
    public ApiResponse<ConsentDecisionResponse> decide(@Valid @RequestBody ConsentDecisionRequest request) {
        UUID userId = CurrentUserContext.requireUserId();
        OAuthClient client = requireEnabledClient(request.clientId());

        Map<String, String> filtered = sanitizeQuery(request.query());
        // SAS consentPage 302 会把 authorize query 裁成 scope/client_id/state,
        // 丢掉 response_type/redirect_uri/code_challenge 等关键参数 —— 强制 PKCE 的
        // 客户端续行时会被 SAS 以 INVALID_REQUEST 400 拒绝。
        // 按 SAS 生成的 consent state 从 oauth_authorization.attributes 恢复原始授权参数。
        filtered = restoreFullAuthorizeQuery(filtered);
        String state = filtered.get("state");

        if (request.approve()) {
            Set<String> clientScopes = parseScopes(client.getScopes());
            // 用户勾选的子集:未传则回退全部开通项;必须 ⊆ 客户端开通项
            Set<String> selected = request.scopes() == null || request.scopes().isEmpty()
                    ? clientScopes
                    : new LinkedHashSet<>(request.scopes());
            if (!clientScopes.containsAll(selected)) {
                throw new AppException("OAUTH_SCOPE_NOT_ALLOWED",
                        "Selected scopes must be a subset of the client's registered scopes");
            }
            if (selected.isEmpty()) {
                throw new AppException("OAUTH_SCOPES_INVALID", "Select at least one scope to grant");
            }
            // 以勾选结果重写 authorize 的 scope,续行流程签发的令牌只含所选权限
            filtered.put("scope", String.join(" ", selected));

            OAuth2AuthorizationConsent consent = OAuth2AuthorizationConsent
                    .withId(client.getId().toString(), userId.toString())
                    .authorities(set -> selected.forEach(name ->
                            set.add(new SimpleGrantedAuthority("SCOPE_" + name))))
                    .build();
            consentService.save(consent);
            auditEventService.record(null, userId, "OAUTH_CONSENT_GRANTED",
                    "OAUTH_CLIENT", client.getClientId(),
                    "{\"scopes\":\"" + String.join(" ", selected) + "\"}");
            return ApiResponse.ok(new ConsentDecisionResponse(toAuthorizeUri(filtered)));
        }

        String redirectUri = filtered.get("redirect_uri");
        String denyUri = requireRegisteredRedirect(client, redirectUri)
                + "?error=access_denied"
                + (state == null ? "" : "&state=" + urlEncode(state));
        auditEventService.record(null, userId, "OAUTH_CONSENT_DENIED",
                "OAUTH_CLIENT", client.getClientId(), "{}");
        return ApiResponse.ok(new ConsentDecisionResponse(denyUri));
    }

    private OAuthClient requireEnabledClient(String clientId) {
        return clientMapper.findByClientId(clientId)
                .filter(client -> "ENABLED".equals(client.getStatus()))
                .orElseThrow(() -> new AppException("OAUTH_CLIENT_NOT_FOUND",
                        "OAuth client is unknown or disabled"));
    }

    private boolean isAlreadyConsented(OAuthClient client, String scope) {
        OAuth2AuthorizationConsent existing = consentService.findById(
                client.getId().toString(), CurrentUserContext.requireUserId().toString());
        if (existing == null) {
            return false;
        }
        Set<String> consented = existing.getScopes();
        return parseScopes(scope).stream().allMatch(consented::contains);
    }

    /** 仅保留白名单参数,任意顺序重组为 /oauth2/authorize 查询串。 */
    private static Map<String, String> sanitizeQuery(String rawQuery) {
        Map<String, String> filtered = new java.util.LinkedHashMap<>();
        if (rawQuery != null && !rawQuery.isBlank()) {
            for (String pair : rawQuery.replaceFirst("^\\?", "").split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = urlDecode(pair.substring(0, eq));
                if (AUTHORIZE_QUERY_WHITELIST.contains(name)) {
                    filtered.putIfAbsent(name, urlDecode(pair.substring(eq + 1)));
                }
            }
        }
        if (!filtered.containsKey("client_id")) {
            throw new AppException("OAUTH_CONSENT_INVALID_QUERY", "client_id is missing");
        }
        return filtered;
    }

    /**
     * query 缺 response_type(SAS consentPage 302 裁剪形态)时,
     * 用 SAS 生成的 consent state 从 oauth_authorization.attributes 里
     * 找回原始 OAuth2AuthorizationRequest,恢复完整授权参数
     * (response_type/redirect_uri/code_challenge/原始 state 等)。
     * 恢复后 SAS 将其视作全新 authorize 请求:已认证 + consent 已存 -> 直接签发 code。
     */
    private Map<String, String> restoreFullAuthorizeQuery(Map<String, String> filtered) {
        if (filtered.containsKey("response_type")) {
            return filtered;
        }
        String consentState = filtered.get("state");
        if (consentState == null || consentState.isBlank()) {
            throw new AppException("OAUTH_CONSENT_INVALID_QUERY",
                    "Authorization query is incomplete (missing response_type) and no state to restore from");
        }
        Map<String, Object> row = authorizationMapper.findByState(consentState)
                .orElseThrow(() -> new AppException("OAUTH_CONSENT_STATE_EXPIRED",
                        "The authorization request has expired or been completed, please restart from the client"));
        // JacksonOAuth2Mapper 开启了 Security 默认类型,attributes 反序列化时
        // OAuth2AuthorizationRequest 会还原成真实对象而非 Map
        Object attributesRaw = jsonMapper.read(String.valueOf(columnValue(row, "attributes")));
        Object requestObj = attributesRaw instanceof Map<?, ?> attributeMap
                ? attributeMap.get(org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest.class.getName())
                : null;
        org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest request = null;
        if (requestObj instanceof org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest typed) {
            request = typed;
        } else if (requestObj instanceof Map<?, ?> mapForm) {
            // 宽容处理:万一以 Map 形态回来,按字段取
            request = org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri(String.valueOf(mapForm.get("authorizationUri")))
                    .clientId(String.valueOf(mapForm.get("clientId")))
                    .redirectUri(String.valueOf(mapForm.get("redirectUri")))
                    .scopes(java.util.Collections.emptySet())
                    .state(mapForm.get("state") == null ? null : String.valueOf(mapForm.get("state")))
                    .build();
        }
        if (request == null) {
            throw new AppException("OAUTH_CONSENT_STATE_EXPIRED",
                    "Cannot restore the original authorization request, please restart from the client");
        }
        Map<String, String> restored = new java.util.LinkedHashMap<>();
        restored.put("response_type", "code");
        restored.put("client_id", filtered.getOrDefault("client_id", request.getClientId()));
        if (request.getRedirectUri() != null) {
            restored.put("redirect_uri", request.getRedirectUri());
        }
        restored.put("scope", filtered.getOrDefault("scope", ""));
        if (request.getState() != null) {
            restored.put("state", request.getState());
        }
        Map<String, Object> additional = request.getAdditionalParameters();
        Object codeChallenge = additional.get("code_challenge");
        Object codeChallengeMethod = additional.get("code_challenge_method");
        if (codeChallenge != null) {
            restored.put("code_challenge", String.valueOf(codeChallenge));
        }
        if (codeChallengeMethod != null) {
            restored.put("code_challenge_method", String.valueOf(codeChallengeMethod));
        }
        Object nonce = additional.get("nonce");
        if (nonce != null) {
            restored.put("nonce", String.valueOf(nonce));
        }
        return restored;
    }

    private static Object columnValue(Map<String, Object> row, String name) {
        return row.containsKey(name) ? row.get(name) : row.get(name.toUpperCase());
    }

    private static String toAuthorizeUri(Map<String, String> filtered) {
        StringBuilder uri = new StringBuilder("/oauth2/authorize?");
        boolean first = true;
        for (Map.Entry<String, String> entry : filtered.entrySet()) {
            if (!first) {
                uri.append('&');
            }
            uri.append(urlEncode(entry.getKey())).append('=').append(urlEncode(entry.getValue()));
            first = false;
        }
        return uri.toString();
    }

    private static String requireRegisteredRedirect(OAuthClient client, String redirectUri) {
        if (redirectUri == null || redirectUri.isBlank()) {
            throw new AppException("OAUTH_REDIRECT_URI_REQUIRED", "redirect_uri is required to deny");
        }
        boolean registered = java.util.Arrays.stream(client.getRedirectUris().split("\\r?\\n"))
                .map(String::trim)
                .anyMatch(redirectUri::equals);
        if (!registered) {
            throw new AppException("OAUTH_REDIRECT_URI_MISMATCH", "redirect_uri is not registered");
        }
        return redirectUri;
    }

    private static Set<String> parseScopes(String scope) {
        if (scope == null || scope.isBlank()) {
            return Set.of();
        }
        return java.util.Arrays.stream(scope.split("[\\s+,]"))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private static String urlEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String urlDecode(String value) {
        return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    public record ScopeEntry(String name, String label, boolean requested) {
    }

    public record ConsentInfoResponse(
            String clientId,
            String clientName,
            String redirectHost,
            List<ScopeEntry> scopes,
            boolean alreadyConsented,
            String continueUri) {
    }

    public record ConsentDecisionRequest(
            @NotBlank String clientId,
            @NotNull Boolean approve,
            /** 用户勾选授予的 scope 子集;空/null 视为客户端开通的全部 */
            Set<String> scopes,
            String query) {
    }

    public record ConsentDecisionResponse(String continueUri) {
    }
}
