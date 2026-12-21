package com.mgdaas.whartonto.identity.model;

import java.util.UUID;

/** Read model of an LDAP identity row under the LOCAL strategy (WHONTO-104). */
public record LdapIdentityView(
        UUID userId,
        UUID identityId,
        String loginName,
        String distinguishedName,
        Integer securityVersion
) {
}
