ALTER TABLE user_account
    ADD COLUMN oidc_subject VARCHAR(255),
    ADD COLUMN oidc_issuer VARCHAR(512);

-- Partial unique index for PostgreSQL; H2 test profile uses MODE=PostgreSQL where supported.
-- Multiple NULL subjects remain allowed under PostgreSQL unique indexes when either column is null.
CREATE UNIQUE INDEX uq_user_account_oidc_identity
    ON user_account (oidc_issuer, oidc_subject);
