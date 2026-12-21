package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.security.SystemAuthorizationService;
import com.mgdaas.whartonto.identity.service.OAuthClientAdminService;
import com.mgdaas.whartonto.identity.service.OAuthClientAdminService.CreateClientCommand;
import com.mgdaas.whartonto.identity.service.OAuthClientAdminService.CreatedClient;
import com.mgdaas.whartonto.identity.service.OAuthClientAdminService.OAuthClientSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * OAuth 客户端(第三方应用)管理端点(WHONTO-103,SYSTEM_ADMIN)。
 * secret 明文仅在创建与轮换的响应中出现一次。
 */
@RestController
@RequestMapping("/api/v1/system/oauth-clients")
public class OAuthClientController {

    private final OAuthClientAdminService adminService;
    private final SystemAuthorizationService authorizationService;

    public OAuthClientController(OAuthClientAdminService adminService,
                                 SystemAuthorizationService authorizationService) {
        this.adminService = adminService;
        this.authorizationService = authorizationService;
    }

    public record SaveClientRequest(
            @NotBlank String clientName,
            @NotNull Boolean confidential,
            @NotEmpty List<String> redirectUris,
            @NotEmpty Set<String> scopes,
            @NotEmpty Set<String> grantTypes,
            @NotNull Boolean requireProofKey,
            @NotNull Boolean requireConsent,
            @NotNull @Min(60) @Max(86400) Integer accessTokenTtlSeconds,
            @NotNull @Min(600) @Max(31536000) Integer refreshTokenTtlSeconds) {
    }

    public record CreatedClientResponse(
            UUID id,
            String clientId,
            String clientName,
            String clientSecret) {
    }

    public record UpdateStatusRequest(@NotBlank String status) {
    }

    @GetMapping
    public ApiResponse<List<OAuthClientSummary>> list() {
        authorizationService.requirePermission(SystemPermission.SYSTEM_OAUTH_CLIENT_READ);
        return ApiResponse.ok(adminService.list());
    }

    @PostMapping
    public ApiResponse<CreatedClientResponse> create(@Valid @RequestBody SaveClientRequest request) {
        authorizationService.requirePermission(SystemPermission.SYSTEM_OAUTH_CLIENT_MANAGE);
        CreatedClient created = adminService.create(CurrentUserContext.requireUserId(), toCommand(request));
        return ApiResponse.ok(new CreatedClientResponse(
                created.client().id(),
                created.client().clientId(),
                created.client().clientName(),
                created.clientSecret()));
    }

    @PatchMapping("/{id}")
    public ApiResponse<OAuthClientSummary> update(
            @PathVariable UUID id, @Valid @RequestBody SaveClientRequest request) {
        authorizationService.requirePermission(SystemPermission.SYSTEM_OAUTH_CLIENT_MANAGE);
        return ApiResponse.ok(adminService.update(CurrentUserContext.requireUserId(), id, toCommand(request)));
    }

    @PostMapping("/{id}/secret")
    public ApiResponse<CreatedClientResponse> rotateSecret(@PathVariable UUID id) {
        authorizationService.requirePermission(SystemPermission.SYSTEM_OAUTH_CLIENT_MANAGE);
        var rotated = adminService.rotateSecret(CurrentUserContext.requireUserId(), id);
        return ApiResponse.ok(new CreatedClientResponse(
                id, rotated.clientId(), null, rotated.clientSecret()));
    }

    @PostMapping("/{id}/status")
    public ApiResponse<OAuthClientSummary> updateStatus(
            @PathVariable UUID id, @Valid @RequestBody UpdateStatusRequest request) {
        authorizationService.requirePermission(SystemPermission.SYSTEM_OAUTH_CLIENT_MANAGE);
        return ApiResponse.ok(adminService.updateStatus(
                CurrentUserContext.requireUserId(), id, request.status()));
    }

    private static CreateClientCommand toCommand(SaveClientRequest request) {
        return new CreateClientCommand(
                request.clientName(),
                request.confidential(),
                request.redirectUris(),
                request.scopes(),
                request.grantTypes(),
                request.requireProofKey(),
                request.requireConsent(),
                request.accessTokenTtlSeconds(),
                request.refreshTokenTtlSeconds());
    }
}
