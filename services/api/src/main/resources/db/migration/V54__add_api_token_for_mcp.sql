-- MCP 能力开放(阶段1):个人访问令牌(PAT),供外部 MCP 客户端以 Bearer 方式调用 /mcp 端点。
-- 令牌仅存 SHA-256 摘要,明文只在创建时返回一次;吊销即删行,或经 user_account.security_version 联动失效。
CREATE TABLE api_token (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES user_account (id),
    name VARCHAR(128) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    last_used_at TIMESTAMP WITH TIME ZONE,
    revoked_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uk_api_token_hash UNIQUE (token_hash)
);

CREATE INDEX idx_api_token_user ON api_token (user_id);
