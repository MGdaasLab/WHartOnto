CREATE TABLE object_search_outbox (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    object_version BIGINT NOT NULL,
    operation VARCHAR(16) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    processed_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(512),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_search_outbox_version UNIQUE (object_record_id, object_version),
    CONSTRAINT ck_object_search_outbox_operation CHECK (operation IN ('UPSERT', 'DELETE'))
);

CREATE TABLE object_set (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_type_id UUID NOT NULL,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    mode VARCHAR(16) NOT NULL,
    visibility VARCHAR(16) NOT NULL,
    owner_id UUID NOT NULL,
    query_json JSON NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_set_owner_name UNIQUE (project_id, owner_id, name),
    CONSTRAINT ck_object_set_mode CHECK (mode IN ('DYNAMIC', 'STATIC')),
    CONSTRAINT ck_object_set_visibility CHECK (visibility IN ('PRIVATE', 'PROJECT'))
);

CREATE TABLE object_set_member (
    object_set_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    position INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (object_set_id, object_record_id),
    CONSTRAINT uk_object_set_member_position UNIQUE (object_set_id, position)
);

