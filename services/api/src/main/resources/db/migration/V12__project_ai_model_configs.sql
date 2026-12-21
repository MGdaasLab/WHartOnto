ALTER TABLE ai_model_config
    ADD COLUMN project_id UUID REFERENCES project(id) ON DELETE CASCADE,
    ADD COLUMN name VARCHAR(128),
    ADD COLUMN model_role VARCHAR(64) NOT NULL DEFAULT 'chat',
    ADD COLUMN is_default BOOLEAN NOT NULL DEFAULT false;

UPDATE ai_model_config
SET name = COALESCE(NULLIF(model, ''), '系统默认模型'),
    is_default = true
WHERE id = 'default';

ALTER TABLE ai_model_config
    ALTER COLUMN name SET NOT NULL;

INSERT INTO ai_model_config (
    id,
    project_id,
    name,
    enabled,
    provider,
    base_url,
    api_key,
    model,
    model_role,
    timeout_seconds,
    is_default,
    updated_by,
    created_at,
    updated_at
)
SELECT
    gen_random_uuid()::text,
    p.id,
    COALESCE(NULLIF(c.model, ''), '默认模型'),
    c.enabled,
    c.provider,
    c.base_url,
    c.api_key,
    c.model,
    c.model_role,
    c.timeout_seconds,
    true,
    c.updated_by,
    now(),
    now()
FROM project p
CROSS JOIN ai_model_config c
WHERE c.id = 'default';

CREATE INDEX idx_ai_model_config_project
    ON ai_model_config(project_id, updated_at DESC);

CREATE UNIQUE INDEX uk_ai_model_config_project_name
    ON ai_model_config(project_id, name)
    WHERE project_id IS NOT NULL;

CREATE UNIQUE INDEX uk_ai_model_config_project_default
    ON ai_model_config(project_id)
    WHERE project_id IS NOT NULL AND is_default = true;

UPDATE menu_item
SET label = 'AI 模型配置',
    path = '/ai/model-config',
    icon = 'bot',
    icon_key = 'bot',
    group_key = 'intelligence',
    group_label = '智能',
    group_sort_order = 40,
    updated_at = now()
WHERE item_key = 'ai-platform';
