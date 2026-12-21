CREATE TABLE object_search_outbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    object_version BIGINT NOT NULL,
    operation VARCHAR(16) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ,
    last_error VARCHAR(512),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_search_outbox_version UNIQUE (object_record_id, object_version),
    CONSTRAINT ck_object_search_outbox_operation CHECK (operation IN ('UPSERT', 'DELETE')),
    CONSTRAINT ck_object_search_outbox_attempt CHECK (attempt_count >= 0)
);

CREATE TABLE object_set (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    mode VARCHAR(16) NOT NULL,
    visibility VARCHAR(16) NOT NULL,
    owner_id UUID NOT NULL REFERENCES user_account(id) ON DELETE RESTRICT,
    query_json JSONB NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_set_owner_name UNIQUE (project_id, owner_id, name),
    CONSTRAINT ck_object_set_mode CHECK (mode IN ('DYNAMIC', 'STATIC')),
    CONSTRAINT ck_object_set_visibility CHECK (visibility IN ('PRIVATE', 'PROJECT')),
    CONSTRAINT ck_object_set_version CHECK (version > 0)
);

CREATE TABLE object_set_member (
    object_set_id UUID NOT NULL REFERENCES object_set(id) ON DELETE CASCADE,
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (object_set_id, object_record_id),
    CONSTRAINT uk_object_set_member_position UNIQUE (object_set_id, position),
    CONSTRAINT ck_object_set_member_position CHECK (position >= 0)
);

CREATE INDEX idx_object_search_outbox_due
    ON object_search_outbox(next_retry_at, created_at)
    WHERE processed_at IS NULL;
CREATE INDEX idx_object_search_outbox_project
    ON object_search_outbox(project_id, object_record_id, object_version DESC);
CREATE INDEX idx_object_set_project_visibility
    ON object_set(project_id, visibility, owner_id, updated_at DESC);
CREATE INDEX idx_object_set_type
    ON object_set(project_id, object_type_id, updated_at DESC);
CREATE INDEX idx_object_set_member_object
    ON object_set_member(object_record_id, object_set_id);

