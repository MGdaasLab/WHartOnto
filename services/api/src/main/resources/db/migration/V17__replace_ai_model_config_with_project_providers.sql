UPDATE menu_item
SET label = 'AI 供应商配置',
    path = '/ai/providers',
    icon = 'bot',
    icon_key = 'bot'
WHERE item_key = 'ai-platform';

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.tables
        WHERE table_schema = current_schema()
          AND table_name = 'system_menu_item'
    ) THEN
        UPDATE system_menu_item
        SET label = 'AI 供应商配置',
            path = '/ai/providers',
            icon = 'bot',
            icon_key = 'bot',
            updated_at = now()
        WHERE item_key = 'ai-platform';
    END IF;
END $$;

DROP TABLE IF EXISTS ai_model_config;

CREATE TABLE ai_provider_config (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    provider_type VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT false,
    base_url VARCHAR(512),
    api_key TEXT,
    timeout_seconds INTEGER NOT NULL DEFAULT 60,
    is_default BOOLEAN NOT NULL DEFAULT false,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_provider_config_id_project UNIQUE (id, project_id)
);

CREATE TABLE ai_provider_model (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    provider_id UUID NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    is_default BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_ai_provider_model_provider_project
        FOREIGN KEY (provider_id, project_id)
        REFERENCES ai_provider_config(id, project_id)
        ON DELETE CASCADE
);

CREATE UNIQUE INDEX uk_ai_provider_project_name
    ON ai_provider_config(project_id, name);

CREATE UNIQUE INDEX uk_ai_provider_project_default
    ON ai_provider_config(project_id)
    WHERE is_default = true;

CREATE UNIQUE INDEX uk_ai_provider_model_name
    ON ai_provider_model(provider_id, model_name);

CREATE UNIQUE INDEX uk_ai_provider_model_default
    ON ai_provider_model(provider_id)
    WHERE is_default = true;

CREATE INDEX idx_ai_provider_model_options
    ON ai_provider_model(project_id, enabled, sort_order);
