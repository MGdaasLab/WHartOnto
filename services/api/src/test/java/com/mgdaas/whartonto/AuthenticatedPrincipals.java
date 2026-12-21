package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;

import java.util.UUID;

/** Fixtures shared by LDAP authentication tests. */
final class AuthenticatedPrincipals {
    private AuthenticatedPrincipals() {
    }

    static AuthenticatedPrincipal ofRole(SystemRole role) {
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID());
        user.setUsername("directoryUser");
        user.setStatus("ACTIVE");
        user.setSecurityVersion(0);
        return new AuthenticatedPrincipal(user, role);
    }
}
