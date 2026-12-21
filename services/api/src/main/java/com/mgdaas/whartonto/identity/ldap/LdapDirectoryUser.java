package com.mgdaas.whartonto.identity.ldap;

/**
 * A directory entry resolved by name for the LOCAL strategy's LDAP backend
 * (WHONTO-104). {@code distinguishedName} is the entry the login password is
 * bound against.
 */
public record LdapDirectoryUser(
        String loginName,
        String distinguishedName,
        String displayName,
        String email
) {
    public LdapDirectoryUser {
        loginName = requireText(loginName, "loginName");
        distinguishedName = requireText(distinguishedName, "distinguishedName");
        displayName = normalize(displayName);
        email = normalize(email);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("LdapDirectoryUser." + field + " must not be blank");
        }
        return value.trim();
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
