-- M4: Action execution and audit (2026-09-03 design)

CREATE TABLE action_type (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    target_object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    parameters_schema_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    property_rules_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    preconditions_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    side_effects_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    version BIGINT NOT NULL DEFAULT 1,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_action_type_project_code UNIQUE (project_id, code),
    CONSTRAINT ck_action_type_status CHECK (status IN ('ENABLED', 'DISABLED')),
    CONSTRAINT ck_action_type_version CHECK (version > 0)
);

CREATE TABLE action_run (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    action_type_id UUID NOT NULL REFERENCES action_type(id) ON DELETE RESTRICT,
    request_id VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
    target_object_set_id UUID REFERENCES object_set(id) ON DELETE SET NULL,
    requested_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    stats_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_code VARCHAR(64),
    error_message VARCHAR(512),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_action_run_request UNIQUE (project_id, request_id),
    CONSTRAINT ck_action_run_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED'))
);

CREATE TABLE action_run_object_result (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    action_run_id UUID NOT NULL REFERENCES action_run(id) ON DELETE CASCADE,
    object_id UUID NOT NULL REFERENCES object_record(id) ON DELETE RESTRICT,
    status VARCHAR(16) NOT NULL,
    error_code VARCHAR(64),
    error_message VARCHAR(512),
    applied_edit_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_action_run_object_result_status CHECK (status IN ('SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_action_run_object_result_edits CHECK (applied_edit_count >= 0)
);

CREATE TABLE object_property_edit (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_id UUID NOT NULL REFERENCES object_record(id) ON DELETE RESTRICT,
    property_id UUID REFERENCES ontology_property(id) ON DELETE RESTRICT,
    property_code VARCHAR(128) NOT NULL,
    action_run_id UUID NOT NULL REFERENCES action_run(id) ON DELETE RESTRICT,
    value_json JSONB,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    applied_object_version BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reverted_at TIMESTAMPTZ,
    CONSTRAINT ck_object_property_edit_status CHECK (status IN ('ACTIVE', 'REVERTED'))
);

CREATE TABLE action_side_effect (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    action_run_id UUID NOT NULL REFERENCES action_run(id) ON DELETE RESTRICT,
    delivery_type VARCHAR(32) NOT NULL DEFAULT 'WEBHOOK',
    payload_json JSONB NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 8,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    lease_owner VARCHAR(128),
    lease_until TIMESTAMPTZ,
    last_error VARCHAR(512),
    dispatched_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_action_side_effect_status CHECK (status IN ('PENDING', 'DISPATCHED', 'FAILED', 'REJECTED', 'DEAD')),
    CONSTRAINT ck_action_side_effect_delivery CHECK (delivery_type IN ('WEBHOOK')),
    CONSTRAINT ck_action_side_effect_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_action_type_project_status ON action_type(project_id, status, updated_at DESC);
CREATE INDEX idx_action_run_project_created ON action_run(project_id, created_at DESC);
CREATE INDEX idx_action_run_type ON action_run(project_id, action_type_id, created_at DESC);
CREATE INDEX idx_action_run_object_result_run ON action_run_object_result(action_run_id, created_at ASC);
CREATE INDEX idx_object_property_edit_object ON object_property_edit(project_id, object_id, created_at DESC);
CREATE INDEX idx_object_property_edit_run ON object_property_edit(project_id, action_run_id);
CREATE INDEX idx_action_side_effect_due
    ON action_side_effect(status, next_attempt_at)
    WHERE status IN ('PENDING', 'FAILED');
CREATE INDEX idx_action_side_effect_run ON action_side_effect(project_id, action_run_id);

-- Seed the action management menu item for existing projects
INSERT INTO menu_item (
    project_id,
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
SELECT
    p.id,
    m.item_key,
    m.label,
    m.path,
    m.icon_key,
    m.icon_key,
    'modeling',
    '建模',
    30,
    true,
    false,
    m.sort_order
FROM project p
CROSS JOIN (VALUES
    ('action-types', '动作管理', '/action-types', 'action', 40)
) AS m(item_key, label, path, icon_key, sort_order)
ON CONFLICT (project_id, item_key) DO UPDATE
SET
    label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = true,
    fixed = false,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();
