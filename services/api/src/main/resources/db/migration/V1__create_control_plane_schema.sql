CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE user_account (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    username VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    email VARCHAR(255),
    password_hash VARCHAR(255),
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE project (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    scenario VARCHAR(64) NOT NULL DEFAULT 'GENERAL',
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID REFERENCES user_account(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE project_member (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    role VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_project_member UNIQUE (project_id, user_id)
);

CREATE TABLE menu_item (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    item_key VARCHAR(64) NOT NULL,
    label VARCHAR(128) NOT NULL,
    path VARCHAR(255) NOT NULL,
    icon VARCHAR(64),
    enabled BOOLEAN NOT NULL DEFAULT true,
    fixed BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_menu_item_key UNIQUE (project_id, item_key)
);

CREATE TABLE ontology_object_type (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    icon VARCHAR(64),
    primary_key_property VARCHAR(64),
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    created_by UUID REFERENCES user_account(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_type_code UNIQUE (project_id, code)
);

CREATE TABLE ontology_property (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT false,
    rule_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_ref VARCHAR(255),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_property_code UNIQUE (object_type_id, code)
);

CREATE TABLE ontology_link_type (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    source_object_type_id UUID NOT NULL REFERENCES ontology_object_type(id),
    target_object_type_id UUID NOT NULL REFERENCES ontology_object_type(id),
    cardinality VARCHAR(32) NOT NULL DEFAULT 'MANY_TO_MANY',
    rule_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_link_type_code UNIQUE (project_id, code)
);

CREATE TABLE canvas_layout (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    layout_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_canvas_layout_project UNIQUE (project_id)
);

CREATE TABLE ontology_version (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    version_no INTEGER NOT NULL,
    schema_snapshot JSONB NOT NULL,
    published_by UUID REFERENCES user_account(id),
    published_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_version UNIQUE (project_id, version_no)
);

CREATE TABLE ontology_proposal (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    diff_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    author_id UUID REFERENCES user_account(id),
    reviewer_id UUID REFERENCES user_account(id),
    submitted_at TIMESTAMPTZ,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE audit_event (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES project(id) ON DELETE SET NULL,
    actor_id UUID REFERENCES user_account(id) ON DELETE SET NULL,
    event_type VARCHAR(128) NOT NULL,
    resource_type VARCHAR(128) NOT NULL,
    resource_id VARCHAR(128),
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_project_member_user ON project_member(user_id);
CREATE INDEX idx_object_type_project ON ontology_object_type(project_id);
CREATE INDEX idx_property_project_object ON ontology_property(project_id, object_type_id);
CREATE INDEX idx_link_type_project ON ontology_link_type(project_id);
CREATE INDEX idx_proposal_project_status ON ontology_proposal(project_id, status);
CREATE INDEX idx_audit_event_project_created ON audit_event(project_id, created_at DESC);
