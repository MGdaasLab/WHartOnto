-- WHONTO-104: LDAP directory users as a password backend under the LOCAL strategy.
-- Widen user_identity to carry LDAP identities: the login name is unique per
-- deployment, the directory DN is stored for traceability, and role assignment
-- rows use role_source 'LDAP' so existing LOCAL/OIDC rows are untouched.

ALTER TABLE user_identity
    DROP CONSTRAINT ck_user_identity_type;

ALTER TABLE user_identity
    ADD CONSTRAINT ck_user_identity_type
        CHECK (identity_type IN ('LOCAL', 'OIDC', 'LDAP'));

ALTER TABLE user_identity
    ADD COLUMN IF NOT EXISTS distinguished_name VARCHAR(512);

CREATE UNIQUE INDEX IF NOT EXISTS uq_user_identity_ldap_login
    ON user_identity (login_name)
    WHERE identity_type = 'LDAP';
