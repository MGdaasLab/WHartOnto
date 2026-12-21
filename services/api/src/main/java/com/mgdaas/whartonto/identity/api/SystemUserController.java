package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.identity.service.SystemUserService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/system/users")
public class SystemUserController {
    private final SystemUserService systemUserService;

    public SystemUserController(SystemUserService systemUserService) {
        this.systemUserService = systemUserService;
    }

    @GetMapping
    public ApiResponse<List<SystemUserSummary>> listUsers() {
        return ApiResponse.ok(systemUserService.listUsers());
    }

    @PostMapping
    public ApiResponse<SystemUserSummary> createUser(@Valid @RequestBody CreateSystemUserRequest request) {
        return ApiResponse.ok(systemUserService.createUser(request));
    }

    @PatchMapping("/{userId}")
    public ApiResponse<SystemUserSummary> updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UpdateSystemUserRequest request
    ) {
        return ApiResponse.ok(systemUserService.updateUser(userId, request));
    }

    @PostMapping("/{userId}/password-reset")
    public ApiResponse<Void> resetPassword(
            @PathVariable UUID userId,
            @Valid @RequestBody ResetSystemUserPasswordRequest request
    ) {
        systemUserService.resetPassword(userId, request);
        return ApiResponse.ok(null);
    }
}
