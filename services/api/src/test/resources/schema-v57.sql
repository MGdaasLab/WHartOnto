-- V57 H2 镜像:内置 OAuth2 授权服务器表结构(不含种子;种子在 data.sql)
CREATE TABLE oauth_client (
    id UUID PRIMARY KEY,
    client_id VARCHAR(64) NOT NULL UNIQUE,
    client_secret_hash VARCHAR(256),
    client_name VARCHAR(128) NOT NULL,
    redirect_uris TEXT NOT NULL DEFAULT '',
    scopes TEXT NOT NULL DEFAULT '',
    grant_types TEXT NOT NULL DEFAULT 'authorization_code,refresh_token',
    require_proof_key BOOLEAN NOT NULL DEFAULT TRUE,
    require_consent BOOLEAN NOT NULL DEFAULT TRUE,
    access_token_ttl_seconds INTEGER NOT NULL DEFAULT 3600,
    refresh_token_ttl_seconds INTEGER NOT NULL DEFAULT 2592000,
    status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_oauth_client_status CHECK (status IN ('ENABLED', 'DISABLED'))
);

CREATE TABLE oauth_authorization (
    id VARCHAR(100) PRIMARY KEY,
    registered_client_id UUID NOT NULL,
    principal_name VARCHAR(64) NOT NULL,
    authorization_grant_type VARCHAR(40),
    authorized_scopes TEXT,
    attributes TEXT,
    state VARCHAR(200),
    authorization_code_value_hash VARCHAR(64),
    authorization_code_issued_at TIMESTAMP WITH TIME ZONE,
    authorization_code_expires_at TIMESTAMP WITH TIME ZONE,
    authorization_code_metadata TEXT,
    access_token_value_hash VARCHAR(64),
    access_token_issued_at TIMESTAMP WITH TIME ZONE,
    access_token_expires_at TIMESTAMP WITH TIME ZONE,
    access_token_metadata TEXT,
    refresh_token_value_hash VARCHAR(64),
    refresh_token_issued_at TIMESTAMP WITH TIME ZONE,
    refresh_token_expires_at TIMESTAMP WITH TIME ZONE,
    refresh_token_metadata TEXT,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_oauth_authorization_client_principal ON oauth_authorization (registered_client_id, principal_name);
CREATE INDEX idx_oauth_authorization_state ON oauth_authorization (state);

CREATE TABLE oauth_consent (
    registered_client_id UUID NOT NULL,
    principal_name VARCHAR(64) NOT NULL,
    authorities TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (registered_client_id, principal_name)
);

CREATE TABLE oauth_signing_key (
    id VARCHAR(32) PRIMARY KEY,
    algorithm VARCHAR(16) NOT NULL,
    public_key_pem TEXT NOT NULL,
    private_key_pem TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);
