ALTER TABLE user_account
    ADD COLUMN security_version INTEGER NOT NULL DEFAULT 0;

UPDATE user_account
SET security_version = token_version;

CREATE TABLE user_identity (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    identity_type VARCHAR(16) NOT NULL,
    login_name VARCHAR(128),
    issuer VARCHAR(512),
    subject VARCHAR(255),
    source_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    last_login_at TIMESTAMP,
    synchronized_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_user_identity_type CHECK (identity_type IN ('LOCAL', 'OIDC'))
);

CREATE UNIQUE INDEX uq_user_identity_local_login
    ON user_identity (login_name)
    WHERE identity_type = 'LOCAL';

CREATE UNIQUE INDEX uq_user_identity_oidc_subject
    ON user_identity (issuer, subject)
    WHERE identity_type = 'OIDC';

CREATE TABLE local_credential (
    user_identity_id UUID PRIMARY KEY REFERENCES user_identity(id) ON DELETE CASCADE,
    password_hash VARCHAR(512),
    password_algorithm VARCHAR(32) NOT NULL,
    credential_version INTEGER NOT NULL DEFAULT 0,
    force_change BOOLEAN NOT NULL DEFAULT FALSE,
    password_changed_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE system_role_assignment (
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    role_source VARCHAR(16) NOT NULL,
    system_role VARCHAR(32) NOT NULL,
    source_reference VARCHAR(512),
    assignment_version INTEGER NOT NULL DEFAULT 0,
    synchronized_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role_source)
);

CREATE TABLE auth_runtime_state (
    id SMALLINT PRIMARY KEY,
    active_strategy VARCHAR(16) NOT NULL,
    auth_epoch BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_auth_runtime_state_singleton CHECK (id = 1)
);

CREATE TABLE auth_session_audit (
    id UUID PRIMARY KEY,
    user_id UUID REFERENCES user_account(id),
    session_id_hash VARCHAR(128),
    event_type VARCHAR(64) NOT NULL,
    auth_strategy VARCHAR(16) NOT NULL,
    reason VARCHAR(128),
    occurred_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status, created_at, updated_at)
SELECT CAST(md5('local:' || id::text) AS UUID),
       id,
       'LOCAL',
       username,
       status,
       created_at,
       updated_at
FROM user_account;

INSERT INTO local_credential (
    user_identity_id,
    password_hash,
    password_algorithm,
    credential_version,
    force_change,
    password_changed_at,
    updated_at
)
SELECT CAST(md5('local:' || id::text) AS UUID),
       password_hash,
       CASE
           WHEN password_hash LIKE '{noop}%' THEN 'NOOP_LEGACY'
           WHEN password_hash IS NULL OR password_hash = '' THEN 'RESET_REQUIRED'
           ELSE 'PLAINTEXT_LEGACY'
       END,
       token_version,
       password_hash IS NULL OR password_hash = '',
       updated_at,
       updated_at
FROM user_account;

INSERT INTO user_identity (
    id, user_id, identity_type, issuer, subject, source_status, created_at, updated_at
)
SELECT CAST(md5('oidc:' || id::text || ':' || oidc_issuer || ':' || oidc_subject) AS UUID),
       id,
       'OIDC',
       oidc_issuer,
       oidc_subject,
       status,
       created_at,
       updated_at
FROM user_account
WHERE NULLIF(BTRIM(oidc_issuer), '') IS NOT NULL
  AND NULLIF(BTRIM(oidc_subject), '') IS NOT NULL;

INSERT INTO system_role_assignment (
    user_id, role_source, system_role, assignment_version, updated_at
)
SELECT id,
       'LOCAL',
       COALESCE(system_role, 'USER'),
       token_version,
       updated_at
FROM user_account;

INSERT INTO auth_runtime_state (id, active_strategy, auth_epoch)
VALUES (1, 'LOCAL', 0);
