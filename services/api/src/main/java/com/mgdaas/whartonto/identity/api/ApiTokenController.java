package com.mgdaas.whartonto.identity.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 个人访问令牌管理:当前登录用户创建/列表/吊销自己的 PAT(用于 MCP Bearer 认证)。
 * 明文令牌仅创建响应返回一次;列表不含哈希与明文。
 * 创建必须携带 scopes(非空、含 "mcp" 总开关、⊆ OAuthScopeCatalog),
 * 未授权 scope 的工具调用会在 MCP 端被拒。
 */
@RestController
@RequestMapping("/api/v1/me/tokens")
public class ApiTokenController {

    private final ApiTokenService apiTokenService;

    public ApiTokenController(ApiTokenService apiTokenService) {
        this.apiTokenService = apiTokenService;
    }

    public record CreateTokenRequest(
            @NotBlank @Size(max = 128) String name,
            @NotEmpty List<String> scopes
    ) {
    }

    public record CreatedTokenResponse(UUID id, String name, String token, List<String> scopes,
                                       String createdAt) {
    }

    /** null 时间戳省略输出,避免前端区分 "null" 与 "从未使用"。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TokenSummaryResponse(UUID id, String name, List<String> scopes, String createdAt,
                                       String lastUsedAt, String revokedAt) {
    }

    @PostMapping
    public ApiResponse<CreatedTokenResponse> create(@Valid @RequestBody CreateTokenRequest request) {
        UUID userId = CurrentUserContext.requireUserId();
        ApiTokenService.CreatedToken created = apiTokenService.create(userId, request.name(), request.scopes());
        return ApiResponse.ok(new CreatedTokenResponse(
                created.id(), created.name(), created.token(), created.scopes(), created.createdAt().toString()));
    }

    @GetMapping
    public ApiResponse<List<TokenSummaryResponse>> list() {
        UUID userId = CurrentUserContext.requireUserId();
        List<TokenSummaryResponse> tokens = apiTokenService.list(userId).stream()
                .map(token -> new TokenSummaryResponse(
                        token.id(),
                        token.name(),
                        token.scopes(),
                        token.createdAt().toString(),
                        token.lastUsedAt() == null ? null : token.lastUsedAt().toString(),
                        token.revokedAt() == null ? null : token.revokedAt().toString()))
                .toList();
        return ApiResponse.ok(tokens);
    }

    @DeleteMapping("/{tokenId}")
    public ApiResponse<Void> revoke(@PathVariable UUID tokenId) {
        UUID userId = CurrentUserContext.requireUserId();
        apiTokenService.revoke(userId, tokenId);
        return ApiResponse.ok(null);
    }
}
