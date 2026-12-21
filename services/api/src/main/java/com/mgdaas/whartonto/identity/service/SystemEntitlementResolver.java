package com.mgdaas.whartonto.identity.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.SystemRoleAssignment;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class SystemEntitlementResolver {
    private final AuthIdentityMapper mapper;

    public SystemEntitlementResolver(AuthIdentityMapper mapper) {
        this.mapper = mapper;
    }

    public SystemRole resolve(UUID userId, AuthStrategyType strategy) {
        // LDAP is a password backend under the LOCAL strategy (WHONTO-104):
        // directory users carry their role in role_source='LDAP' rows while
        // the active strategy stays LOCAL, so fall back to the LDAP source.
        return mapper.findSystemRoleAssignment(userId, AuthStrategyType.LOCAL.name())
                .or(() -> mapper.findSystemRoleAssignment(userId, "LDAP"))
                .map(SystemRoleAssignment::systemRole)
                .map(SystemRole::valueOf)
                .orElseThrow(() -> new AppException(
                        "AUTH_SYSTEM_ROLE_MISSING",
                        "No system role is assigned for the active authentication strategy"));
    }
}
