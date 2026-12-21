-- WHONTO-79 Quiver analysis dashboard: analysis contexts + persisted dashboards

CREATE TABLE analysis_context (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    source_type VARCHAR(32) NOT NULL,
    -- ON DELETE CASCADE 而非 SET NULL:ck_analysis_context_source_payload 要求 OBJECT_SET
    -- 来源的 object_set_id 非空,SET NULL 会违反该 CHECK 并让对象集永久无法删除;
    -- 且上下文离开对象集后无法回放(前端按 objectSetId 重新取成员),故随对象集一并清理。
    object_set_id UUID REFERENCES object_set(id) ON DELETE CASCADE,
    query_json JSONB,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    summary_json JSONB NOT NULL,
    created_by UUID NOT NULL REFERENCES user_account(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '7 days',
    consumed_at TIMESTAMPTZ,
    CONSTRAINT ck_analysis_context_source CHECK (source_type IN ('OBJECT_SET', 'QUERY')),
    CONSTRAINT ck_analysis_context_source_payload CHECK (
        (source_type = 'OBJECT_SET' AND object_set_id IS NOT NULL AND query_json IS NULL)
        OR (source_type = 'QUERY' AND object_set_id IS NULL AND query_json IS NOT NULL)
    )
);

CREATE INDEX idx_analysis_context_project_created
    ON analysis_context(project_id, created_by, created_at DESC);
CREATE INDEX idx_analysis_context_expiry
    ON analysis_context(expires_at)
    WHERE consumed_at IS NULL;

CREATE TABLE quiver_dashboard (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    params_json JSONB NOT NULL,
    cards_json JSONB NOT NULL,
    owner_id UUID NOT NULL REFERENCES user_account(id) ON DELETE RESTRICT,
    visibility VARCHAR(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_quiver_dashboard_owner_name UNIQUE (project_id, owner_id, name),
    CONSTRAINT ck_quiver_dashboard_visibility CHECK (visibility IN ('PRIVATE', 'PROJECT')),
    CONSTRAINT ck_quiver_dashboard_version CHECK (version > 0)
);

CREATE INDEX idx_quiver_dashboard_project
    ON quiver_dashboard(project_id, visibility, updated_at DESC);

-- Seed the Quiver menu item as a system menu entry (智能 group, after AI platform)
INSERT INTO system_menu_item (
    item_key,
    label,
    path,
    icon,
    icon_key,
    group_key,
    group_label,
    group_sort_order,
    enabled,
    fixed,
    sort_order
)
VALUES (
    'quiver',
    '高级分析看板',
    '/quiver',
    'chart',
    'chart',
    'intelligence',
    '智能',
    40,
    true,
    false,
    20
)
ON CONFLICT (item_key) DO UPDATE
SET label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = EXCLUDED.enabled,
    fixed = EXCLUDED.fixed,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();
