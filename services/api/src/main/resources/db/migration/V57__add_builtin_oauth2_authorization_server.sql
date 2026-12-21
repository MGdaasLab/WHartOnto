-- WHONTO-103 内置 OAuth2 授权服务器(自建,不依赖 Keycloak):
-- oauth_client        管理员注册的第三方应用(SAS RegisteredClient 持久化)
-- oauth_authorization 授权码/访问令牌/刷新令牌存储(SAS OAuth2Authorization,凭据列存 SHA-256 摘要)
-- oauth_consent       用户"记住授权"记录(SAS OAuth2AuthorizationConsent)
-- oauth_signing_key   JWT 签名 RSA 密钥(首次启动生成并持久化,保证多实例/重启后 token 仍可验签)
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

-- 种子:文档演示用 public client(PKCE 必须,无 secret)
INSERT INTO oauth_client (id, client_id, client_name, redirect_uris, scopes, grant_types, require_proof_key, require_consent, created_by)
VALUES ('60000000-0000-0000-0000-000000000001', 'whartonto-mcp-demo', 'WhartOnto MCP 演示客户端',
        'http://localhost:8765/callback', 'profile ontology:read object:read mcp',
        'authorization_code,refresh_token', TRUE, TRUE, '00000000-0000-0000-0000-000000000001');

-- 系统菜单:OAuth 应用管理(管理组,复用 SYSTEM_USER_MANAGE 权限门)
INSERT INTO system_menu_item (item_key, label, path, icon, icon_key, group_key, group_label, group_sort_order, enabled, fixed, sort_order)
VALUES ('oauth-clients', 'OAuth 应用', '/system/oauth-clients', 'key', 'key', 'admin', '管理', 50, true, false, 40);
