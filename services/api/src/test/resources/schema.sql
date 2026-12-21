CREATE TABLE user_account (
    id UUID PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(128) NOT NULL,
    email VARCHAR(255),
    avatar_url TEXT,
    password_hash VARCHAR(255),
    token_version INTEGER NOT NULL DEFAULT 0,
    security_version INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    system_role VARCHAR(64) NOT NULL DEFAULT 'USER',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_account_system_role CHECK (system_role IN ('SYSTEM_ADMIN', 'SYSTEM_AUDITOR', 'USER'))
);

CREATE TABLE user_identity (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    identity_type VARCHAR(16) NOT NULL,
    login_name VARCHAR(128),
    issuer VARCHAR(512),
    subject VARCHAR(255),
    distinguished_name VARCHAR(512),
    source_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    last_login_at TIMESTAMP WITH TIME ZONE,
    synchronized_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_user_identity_type CHECK (identity_type IN ('LOCAL', 'LDAP'))
);

CREATE UNIQUE INDEX uq_user_identity_local_login
    ON user_identity (login_name);

CREATE TABLE local_credential (
    user_identity_id UUID PRIMARY KEY REFERENCES user_identity(id) ON DELETE CASCADE,
    password_hash VARCHAR(512),
    password_algorithm VARCHAR(32) NOT NULL,
    credential_version INTEGER NOT NULL DEFAULT 0,
    force_change BOOLEAN NOT NULL DEFAULT false,
    password_changed_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE system_role_assignment (
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    role_source VARCHAR(16) NOT NULL,
    system_role VARCHAR(32) NOT NULL,
    source_reference VARCHAR(512),
    assignment_version INTEGER NOT NULL DEFAULT 0,
    synchronized_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, role_source)
);

CREATE TABLE auth_runtime_state (
    id SMALLINT PRIMARY KEY,
    active_strategy VARCHAR(16) NOT NULL,
    auth_epoch BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT ck_auth_runtime_state_singleton CHECK (id = 1)
);

INSERT INTO auth_runtime_state (id, active_strategy, auth_epoch)
VALUES (1, 'LOCAL', 0);

CREATE TABLE auth_session_audit (
    id UUID PRIMARY KEY,
    user_id UUID REFERENCES user_account(id),
    session_id_hash VARCHAR(128),
    event_type VARCHAR(64) NOT NULL,
    auth_strategy VARCHAR(16) NOT NULL,
    reason VARCHAR(128),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE api_token (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES user_account (id),
    name VARCHAR(128) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    scopes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    last_used_at TIMESTAMP WITH TIME ZONE,
    revoked_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uk_api_token_hash UNIQUE (token_hash)
);

CREATE TABLE project (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE project_member (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    user_id UUID NOT NULL,
    role VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_project_member UNIQUE (project_id, user_id),
    CONSTRAINT ck_project_member_role CHECK (role IN ('PROJECT_ADMIN', 'ONTOLOGY_EDITOR', 'ANALYST', 'VIEWER'))
);

CREATE TABLE system_menu_item (
    id UUID PRIMARY KEY,
    item_key VARCHAR(64) NOT NULL UNIQUE,
    label VARCHAR(128) NOT NULL,
    path VARCHAR(255) NOT NULL,
    icon VARCHAR(64),
    icon_key VARCHAR(64),
    group_key VARCHAR(64) NOT NULL DEFAULT 'overview',
    group_label VARCHAR(64) NOT NULL DEFAULT '概览',
    group_sort_order INTEGER NOT NULL DEFAULT 10,
    enabled BOOLEAN NOT NULL DEFAULT true,
    fixed BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE audit_event (
    id UUID PRIMARY KEY,
    project_id UUID,
    actor_id UUID,
    event_type VARCHAR(128) NOT NULL,
    resource_type VARCHAR(128) NOT NULL,
    resource_id VARCHAR(128),
    payload_json JSON NOT NULL DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE ai_provider_config (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    provider_type VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT false,
    base_url VARCHAR(512),
    api_key TEXT,
    timeout_seconds INTEGER NOT NULL DEFAULT 60,
    is_default BOOLEAN NOT NULL DEFAULT false,
    updated_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    default_project_id UUID GENERATED ALWAYS AS (CASE WHEN is_default THEN project_id ELSE NULL END),
    CONSTRAINT uk_ai_provider_project_name UNIQUE (project_id, name),
    CONSTRAINT uk_ai_provider_config_id_project UNIQUE (id, project_id)
);

CREATE TABLE ai_provider_model (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    provider_id UUID NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    is_default BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    default_provider_id UUID GENERATED ALWAYS AS (CASE WHEN is_default THEN provider_id ELSE NULL END),
    CONSTRAINT uk_ai_provider_model_name UNIQUE (provider_id, model_name),
    CONSTRAINT fk_ai_provider_model_provider_project
        FOREIGN KEY (provider_id, project_id)
        REFERENCES ai_provider_config(id, project_id)
);

CREATE UNIQUE INDEX uk_ai_provider_project_default
    ON ai_provider_config(default_project_id);

CREATE UNIQUE INDEX uk_ai_provider_model_default
    ON ai_provider_model(default_provider_id);

CREATE TABLE ai_conversation (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    title VARCHAR(200) NOT NULL DEFAULT '',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    deleted_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_ai_conversation_project_branch
    ON ai_conversation(project_id, branch_id, updated_at DESC);

CREATE TABLE ai_message (
    id UUID PRIMARY KEY,
    conversation_id UUID NOT NULL,
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    tool_events_json TEXT,
    segments_json TEXT,
    usage_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_ai_message_conversation
        FOREIGN KEY (conversation_id)
        REFERENCES ai_conversation(id)
);

CREATE INDEX idx_ai_message_conversation
    ON ai_message(conversation_id, created_at);

CREATE TABLE ontology_object_type (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    primary_key_property VARCHAR(64),
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_type_code UNIQUE (project_id, code)
);

CREATE TABLE ontology_property (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_type_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64) NOT NULL,
    required BOOLEAN NOT NULL DEFAULT false,
    rule_json JSON NOT NULL DEFAULT '{}',
    source_ref VARCHAR(255),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_property_code UNIQUE (object_type_id, code)
);

CREATE TABLE ontology_link_type (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    source_object_type_id UUID NOT NULL,
    target_object_type_id UUID NOT NULL,
    cardinality VARCHAR(32) NOT NULL DEFAULT 'MANY_TO_MANY',
    rule_json JSON NOT NULL DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_link_type_code UNIQUE (project_id, code)
);

CREATE TABLE canvas_layout (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL UNIQUE,
    layout_json JSON NOT NULL DEFAULT '{}',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE ontology_proposal (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    diff_json JSON NOT NULL DEFAULT '{}',
    branch_id UUID,
    target_branch VARCHAR(64) NOT NULL DEFAULT 'main',
    base_version_no INTEGER NOT NULL DEFAULT 0,
    author_id UUID,
    reviewer_id UUID,
    submitted_at TIMESTAMP WITH TIME ZONE,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE ontology_version (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    version_no INTEGER NOT NULL,
    schema_snapshot JSON NOT NULL,
    published_by UUID,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_version UNIQUE (project_id, version_no)
);

CREATE TABLE ontology_branch (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    base_version_id UUID,
    base_version_no INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uk_ontology_branch_open_name
    ON ontology_branch(project_id, name);

CREATE TABLE ontology_commit (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    commit_no INTEGER NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    diff_json JSON NOT NULL,
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_commit_no UNIQUE (branch_id, commit_no)
);

CREATE TABLE data_source (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    code VARCHAR(64) NOT NULL,
    type VARCHAR(64) NOT NULL,
    config_json JSON NOT NULL DEFAULT '{}',
    external_ref_json JSON NOT NULL DEFAULT '{}',
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_source_code UNIQUE (project_id, code)
);

CREATE TABLE data_source_secret (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    data_source_id UUID NOT NULL,
    secret_key VARCHAR(128) NOT NULL,
    secret_ref VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_source_secret_key UNIQUE (data_source_id, secret_key)
);

CREATE TABLE data_schema_snapshot (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    data_source_id UUID NOT NULL,
    snapshot_json JSON NOT NULL DEFAULT '{}',
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE data_dataset (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    data_source_id UUID NOT NULL,
    schema_snapshot_id UUID,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    dataset_type VARCHAR(64) NOT NULL DEFAULT 'TABLE',
    external_name VARCHAR(255) NOT NULL,
    sync_mode VARCHAR(64) NOT NULL DEFAULT 'FULL_REFRESH',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_dataset_code UNIQUE (project_id, data_source_id, code)
);

CREATE TABLE data_field (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    schema_snapshot_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64) NOT NULL,
    nullable BOOLEAN NOT NULL DEFAULT true,
    ordinal INTEGER NOT NULL DEFAULT 0,
    raw_type VARCHAR(128),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_field_snapshot_code UNIQUE (dataset_id, schema_snapshot_id, code)
);

CREATE TABLE ontology_mapping (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    object_type_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    schema_snapshot_id UUID,
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE ontology_mapping_field (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    source_field_id UUID NOT NULL,
    target_property_id UUID NOT NULL,
    field_role VARCHAR(64) NOT NULL DEFAULT 'PROPERTY',
    transform_expression TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_mapping_field_property UNIQUE (mapping_id, target_property_id)
);

CREATE TABLE action_type (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    target_object_type_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ENABLED',
    parameters_schema_json JSON NOT NULL DEFAULT '[]',
    property_rules_json JSON NOT NULL DEFAULT '[]',
    preconditions_json JSON NOT NULL DEFAULT '[]',
    side_effects_json JSON NOT NULL DEFAULT '[]',
    version BIGINT NOT NULL DEFAULT 1,
    created_by UUID,
    updated_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_action_type_project_code UNIQUE (project_id, code)
);

CREATE TABLE action_run (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    action_type_id UUID NOT NULL,
    request_id VARCHAR(128) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
    target_object_set_id UUID,
    requested_by UUID,
    stats_json JSON NOT NULL DEFAULT '{}',
    error_code VARCHAR(64),
    error_message VARCHAR(512),
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    finished_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_action_run_request UNIQUE (project_id, request_id)
);

CREATE TABLE action_run_object_result (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    action_run_id UUID NOT NULL,
    object_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL,
    error_code VARCHAR(64),
    error_message VARCHAR(512),
    applied_edit_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE TABLE object_property_edit (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_id UUID NOT NULL,
    property_id UUID,
    property_code VARCHAR(128) NOT NULL,
    action_run_id UUID NOT NULL,
    value_json JSON,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    applied_object_version BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    reverted_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE action_side_effect (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    action_run_id UUID NOT NULL,
    delivery_type VARCHAR(32) NOT NULL DEFAULT 'WEBHOOK',
    payload_json JSON NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 8,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    lease_owner VARCHAR(128),
    lease_until TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(512),
    dispatched_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_action_type_project_status ON action_type(project_id, status, updated_at DESC);
CREATE INDEX idx_action_run_project_created ON action_run(project_id, created_at DESC);
CREATE INDEX idx_action_run_object_result_run ON action_run_object_result(action_run_id, created_at ASC);
CREATE INDEX idx_object_property_edit_object ON object_property_edit(project_id, object_id, created_at DESC);
CREATE INDEX idx_object_property_edit_run ON object_property_edit(project_id, action_run_id);
CREATE INDEX idx_action_side_effect_due ON action_side_effect(status, next_attempt_at);
CREATE INDEX idx_action_side_effect_run ON action_side_effect(project_id, action_run_id);

CREATE TABLE ai_agent_run (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    conversation_id UUID,
    scenario VARCHAR(50) NOT NULL,
    skill_key VARCHAR(100),
    skill_scope VARCHAR(20) NOT NULL,
    execution_mode VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    principal_type VARCHAR(20) NOT NULL,
    principal_id UUID NOT NULL,
    model_id UUID,
    lease_owner VARCHAR(100),
    lease_until TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    finished_at TIMESTAMP WITH TIME ZONE,
    error_code VARCHAR(60),
    error_message VARCHAR(512)
);

CREATE INDEX idx_ai_agent_run_project_created ON ai_agent_run(project_id, created_at DESC);
CREATE INDEX idx_ai_agent_run_conversation ON ai_agent_run(conversation_id);

CREATE TABLE ai_agent_event (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES ai_agent_run(id) ON DELETE CASCADE,
    project_id UUID NOT NULL,
    sequence_number BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_agent_event_seq UNIQUE (run_id, sequence_number)
);

CREATE INDEX idx_ai_agent_event_run ON ai_agent_event(run_id, sequence_number);

CREATE TABLE ai_agent_invocation (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES ai_agent_run(id) ON DELETE CASCADE,
    project_id UUID NOT NULL,
    tool_name VARCHAR(150) NOT NULL,
    args_json TEXT NOT NULL,
    args_hash VARCHAR(64) NOT NULL,
    risk VARCHAR(20) NOT NULL,
    execution_mode VARCHAR(30) NOT NULL,
    decision VARCHAR(20) NOT NULL,
    status VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(100),
    result_json TEXT,
    error_code VARCHAR(60),
    approved_by UUID,
    approved_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_agent_invocation_run ON ai_agent_invocation(run_id, created_at);
-- PostgreSQL NULLS DISTINCT 语义下多行 NULL 不冲突；H2 同样允许，幂等键唯一性由服务层按需校验
CREATE UNIQUE INDEX uk_ai_agent_invocation_idem ON ai_agent_invocation(idempotency_key);

-- WHONTO-38 data-level authorization
CREATE TABLE security_marking (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(512),
    color VARCHAR(32),
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_security_marking_code UNIQUE (project_id, code)
);
CREATE TABLE marking_rule (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    object_type_id UUID NOT NULL,
    marking_id UUID NOT NULL,
    condition_json JSON NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID,
    updated_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_marking_rule UNIQUE (project_id, name)
);
CREATE TABLE object_marking (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    marking_id UUID NOT NULL,
    source VARCHAR(16) NOT NULL,
    marking_rule_id UUID,
    granted_reason VARCHAR(512),
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_marking UNIQUE (object_record_id, marking_id)
);
CREATE INDEX idx_object_marking_record ON object_marking(object_record_id);
CREATE INDEX idx_object_marking_project_marking ON object_marking(project_id, marking_id);
CREATE TABLE member_data_grant (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    user_id UUID NOT NULL,
    object_type_id UUID,
    property_id UUID,
    action_type_id UUID,
    grant_type VARCHAR(24) NOT NULL,
    reason VARCHAR(512),
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);
CREATE TABLE member_marking_clearance (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    user_id UUID NOT NULL,
    marking_id UUID NOT NULL,
    granted_by UUID,
    granted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    reason VARCHAR(512),
    CONSTRAINT uk_member_clearance UNIQUE (project_id, user_id, marking_id)
);
