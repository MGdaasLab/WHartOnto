package com.mgdaas.whartonto.identity.ldap;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.config.AuthProperties;

import java.util.Optional;

import org.springframework.stereotype.Component;

/**
 * Bridges the LOCAL strategy to the LDAP directory backend (WHONTO-104). The
 * strategy stays clean of Spring LDAP types; tests inject a fake
 * {@link LdapAuthenticator} here.
 */
@Component
public class LdapBindAuthenticationSupport {
    private final LdapAuthenticator authenticator;

    public LdapBindAuthenticationSupport(LdapAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    /** Whether the LDAP directory backend is switched on for this deployment. */
    public boolean enabled(AuthProperties.Local.Ldap ldap) {
        return ldap != null && ldap.isEnabled();
    }

    public Optional<LdapDirectoryUser> bind(String loginName, String password, AuthProperties.Local.Ldap ldap) {
        if (!enabled(ldap)) {
            return Optional.empty();
        }
        try {
            return authenticator.authenticate(loginName, password);
        } catch (AppException exception) {
            throw exception;
        } catch (RuntimeException infrastructure) {
            throw new AppException(
                    "AUTH_LDAP_UNAVAILABLE",
                    "LDAP directory is unavailable",
                    infrastructure);
        }
    }
}
