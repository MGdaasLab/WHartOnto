-- WHONTO-38: data-level authorization (2026-10-28 design)

CREATE TABLE security_marking (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    color VARCHAR(32),
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_security_marking_code UNIQUE (project_id, code)
);

CREATE TABLE marking_rule (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE CASCADE,
    marking_id UUID NOT NULL REFERENCES security_marking(id) ON DELETE RESTRICT,
    condition_json JSONB NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_marking_rule UNIQUE (project_id, name)
);

CREATE TABLE object_marking (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    marking_id UUID NOT NULL REFERENCES security_marking(id) ON DELETE RESTRICT,
    source VARCHAR(16) NOT NULL,
    marking_rule_id UUID REFERENCES marking_rule(id) ON DELETE SET NULL,
    granted_reason VARCHAR(512),
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_marking UNIQUE (object_record_id, marking_id),
    CONSTRAINT ck_object_marking_source CHECK (source IN ('MANUAL', 'RULE'))
);
CREATE INDEX idx_object_marking_record ON object_marking(object_record_id);
CREATE INDEX idx_object_marking_project_marking ON object_marking(project_id, marking_id);

CREATE TABLE member_data_grant (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    object_type_id UUID REFERENCES ontology_object_type(id) ON DELETE CASCADE,
    property_id UUID REFERENCES ontology_property(id) ON DELETE CASCADE,
    action_type_id UUID REFERENCES action_type(id) ON DELETE CASCADE,
    grant_type VARCHAR(24) NOT NULL,
    reason VARCHAR(512),
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_member_data_grant_type CHECK (grant_type IN ('OBJECT_TYPE_DENY', 'PROPERTY_VIEW_DENY', 'PROPERTY_EDIT_DENY', 'ACTION_APPLY_DENY'))
);
CREATE UNIQUE INDEX uk_member_data_grant ON member_data_grant(
    project_id, user_id, grant_type,
    COALESCE(object_type_id, '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(property_id,    '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(action_type_id, '00000000-0000-0000-0000-000000000000'::uuid)
);
CREATE INDEX idx_member_data_grant_user ON member_data_grant(project_id, user_id);

CREATE TABLE member_marking_clearance (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    marking_id UUID NOT NULL REFERENCES security_marking(id) ON DELETE CASCADE,
    granted_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    granted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reason VARCHAR(512),
    CONSTRAINT uk_member_clearance UNIQUE (project_id, user_id, marking_id)
);

INSERT INTO menu_item (
    project_id, item_key, label, path, icon, icon_key, group_key, group_label,
    group_sort_order, enabled, fixed, sort_order
)
SELECT p.id, 'data-permissions', '数据权限', '/data-permissions', 'shield', 'shield',
       'admin', '管理', 50, true, false, 55
FROM project p
ON CONFLICT (project_id, item_key) DO UPDATE
SET label = EXCLUDED.label, path = EXCLUDED.path, icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key, group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label, group_sort_order = EXCLUDED.group_sort_order,
    enabled = true, fixed = false, sort_order = EXCLUDED.sort_order, updated_at = now();
