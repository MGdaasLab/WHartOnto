package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.model.SystemRole;

import java.util.EnumSet;
import java.util.Set;

public final class SystemPermissionPolicy {
    private static final Set<SystemPermission> SYSTEM_ADMIN_PERMISSIONS = EnumSet.allOf(SystemPermission.class);
    private static final Set<SystemPermission> SYSTEM_AUDITOR_PERMISSIONS = EnumSet.of(SystemPermission.SYSTEM_AUDIT_READ);
    private static final Set<SystemPermission> USER_PERMISSIONS = EnumSet.noneOf(SystemPermission.class);

    private SystemPermissionPolicy() {
    }

    public static Set<SystemPermission> permissionsFor(SystemRole role) {
        return switch (role) {
            case SYSTEM_ADMIN -> SYSTEM_ADMIN_PERMISSIONS;
            case SYSTEM_AUDITOR -> SYSTEM_AUDITOR_PERMISSIONS;
            case USER -> USER_PERMISSIONS;
        };
    }
}
