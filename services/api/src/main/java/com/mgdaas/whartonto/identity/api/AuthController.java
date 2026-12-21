package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.auth.AuthenticationStrategyRegistry;
import com.mgdaas.whartonto.identity.model.AuthRuntimeState;
import com.mgdaas.whartonto.identity.service.AuthService;
import com.mgdaas.whartonto.identity.session.AuthRuntimeStateService;
import com.mgdaas.whartonto.identity.session.AuthSessionCookieService;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService authService;
    private final AuthenticationStrategyRegistry strategyRegistry;
    private final AuthRuntimeStateService runtimeStateService;
    private final AuthSessionService sessionService;
    private final AuthSessionCookieService cookieService;

    public AuthController(
            AuthService authService,
            AuthenticationStrategyRegistry strategyRegistry,
            AuthRuntimeStateService runtimeStateService,
            AuthSessionService sessionService,
            AuthSessionCookieService cookieService
    ) {
        this.authService = authService;
        this.strategyRegistry = strategyRegistry;
        this.runtimeStateService = runtimeStateService;
        this.sessionService = sessionService;
        this.cookieService = cookieService;
    }

    @GetMapping("/config")
    public ApiResponse<AuthConfigResponse> config() {
        return ApiResponse.ok(new AuthConfigResponse(
                AuthStrategyType.LOCAL,
                "/api/v1/auth/session",
                "/api/v1/auth/session",
                "PASSWORD"));
    }

    @PostMapping("/session")
    public ApiResponse<MeResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletResponse response
    ) {
        AuthenticatedPrincipal principal = strategyRegistry.active().authenticate(request);
        AuthRuntimeState runtime = runtimeStateService.requireCurrent();
        var session = sessionService.create(
                principal.user().getId(),
                strategyRegistry.active().type(),
                runtime.authEpoch(),
                principal.user().getSecurityVersion(),
                "LOGIN_" + principal.credentialSource().name());
        cookieService.write(response, session.id());
        return ApiResponse.ok(authService.describeSession(principal.user(), principal.systemRole()));
    }

    @DeleteMapping("/session")
    public ApiResponse<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        cookieService.read(request).ifPresent(sessionId -> sessionService.revoke(sessionId, "LOGOUT"));
        cookieService.clear(response);
        return ApiResponse.ok(null);
    }

    @GetMapping("/me")
    public ApiResponse<MeResponse> me() {
        return ApiResponse.ok(authService.me());
    }

    @GetMapping("/profile")
    public ApiResponse<UserSummary> profile() {
        return ApiResponse.ok(authService.me().user());
    }

    @PatchMapping("/profile")
    public ApiResponse<UserSummary> updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(authService.updateProfile(request));
    }

    @PostMapping("/profile/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(request);
        return ApiResponse.ok(null);
    }
}
