package com.mgdaas.whartonto.identity.auth;

import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;

public record AuthenticatedPrincipal(
        UserAccount user,
        SystemRole systemRole,
        CredentialSource credentialSource
) {
    public AuthenticatedPrincipal(UserAccount user, SystemRole systemRole) {
        this(user, systemRole, CredentialSource.LOCAL_DB);
    }
}
