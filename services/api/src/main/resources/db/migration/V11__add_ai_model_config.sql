CREATE TABLE ai_model_config (
    id VARCHAR(64) PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT false,
    provider VARCHAR(64) NOT NULL DEFAULT 'openai-compatible',
    base_url VARCHAR(512),
    api_key TEXT,
    model VARCHAR(128),
    timeout_seconds INTEGER NOT NULL DEFAULT 60,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO ai_model_config (id, enabled, provider, timeout_seconds)
VALUES ('default', false, 'openai-compatible', 60);
