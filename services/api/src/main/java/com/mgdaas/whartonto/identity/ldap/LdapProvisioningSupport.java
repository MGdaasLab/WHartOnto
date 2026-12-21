package com.mgdaas.whartonto.identity.ldap;

import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;

/**
 * Creates or refreshes the local account backing a directory user
 * (WHONTO-104). Kept as an interface so the LOCAL strategy stays unit-testable
 * without a database.
 */
public interface LdapProvisioningSupport {
    AuthenticatedPrincipal provision(LdapDirectoryUser directoryUser);
}
