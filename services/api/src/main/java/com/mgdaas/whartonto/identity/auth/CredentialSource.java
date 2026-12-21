package com.mgdaas.whartonto.identity.auth;

/** What verified the password for this login (WHONTO-104 audit trail). */
public enum CredentialSource {
    LOCAL_DB,
    LDAP
}
