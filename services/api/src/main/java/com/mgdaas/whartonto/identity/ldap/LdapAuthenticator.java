package com.mgdaas.whartonto.identity.ldap;

import java.util.Optional;

/**
 * Verifies credentials against an LDAP directory (WHONTO-104). Implementations
 * resolve the login name to a directory entry and bind with the supplied
 * password; an empty result means the directory rejected the bind or no unique
 * entry matched. Infrastructure failures surface as AUTH_LDAP_UNAVAILABLE.
 */
public interface LdapAuthenticator {
    Optional<LdapDirectoryUser> authenticate(String loginName, String password);
}
