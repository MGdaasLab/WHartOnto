package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.service.SystemEntitlementResolver;
import org.springframework.stereotype.Service;

@Service
public class SystemAuthorizationService {
    private final SystemEntitlementResolver entitlementResolver;

    public SystemAuthorizationService(SystemEntitlementResolver entitlementResolver) {
        this.entitlementResolver = entitlementResolver;
    }

    public void requirePermission(SystemPermission permission) {
        CurrentUser currentUser = CurrentUserContext.requireCurrent();
        SystemRole role = entitlementResolver.resolve(currentUser.id(), currentUser.authStrategy());
        if (!SystemPermissionPolicy.permissionsFor(role).contains(permission)) {
            throw new AppException("SYSTEM_FORBIDDEN", "Current user is not allowed to perform this system operation");
        }
    }

    public SystemRole parseRole(String roleText) {
        if (roleText == null || roleText.isBlank()) {
            return SystemRole.USER;
        }
        try {
            return SystemRole.valueOf(roleText);
        } catch (IllegalArgumentException exception) {
            throw new AppException("INVALID_SYSTEM_ROLE", "Unsupported system role: " + roleText);
        }
    }
}
