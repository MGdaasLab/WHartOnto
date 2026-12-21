CREATE TABLE authz_outbox_event (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_owner VARCHAR(128),
    lease_until TIMESTAMP,
    last_error VARCHAR(1024),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP,
    CONSTRAINT uq_authz_outbox_aggregate_sequence UNIQUE (aggregate_type, aggregate_id, sequence),
    CONSTRAINT ck_authz_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'PROCESSED', 'FAILED')),
    CONSTRAINT ck_authz_outbox_attempts CHECK (attempts >= 0)
);

CREATE INDEX ix_authz_outbox_pending
    ON authz_outbox_event (status, available_at, created_at);

CREATE TABLE nifi_projection (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES pipeline_workspace(id) ON DELETE CASCADE,
    desired_version BIGINT NOT NULL DEFAULT 0,
    applied_version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    mode VARCHAR(16) NOT NULL DEFAULT 'DRY_RUN',
    retry_at TIMESTAMP,
    lease_owner VARCHAR(128),
    lease_until TIMESTAMP,
    last_error VARCHAR(1024),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_nifi_projection_workspace UNIQUE (workspace_id),
    CONSTRAINT ck_nifi_projection_status CHECK (status IN ('PENDING', 'APPLYING', 'READY', 'FAILED')),
    CONSTRAINT ck_nifi_projection_mode CHECK (mode IN ('DRY_RUN', 'ENFORCE')),
    CONSTRAINT ck_nifi_projection_versions CHECK (desired_version >= 0 AND applied_version >= 0)
);

CREATE INDEX ix_nifi_projection_failed
    ON nifi_projection (status, retry_at);

CREATE TABLE nifi_projection_member (
    projection_id UUID NOT NULL REFERENCES nifi_projection(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    group_name VARCHAR(128) NOT NULL,
    owned BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (projection_id, user_id, group_name)
);

CREATE TABLE nifi_projection_policy (
    projection_id UUID NOT NULL REFERENCES nifi_projection(id) ON DELETE CASCADE,
    resource VARCHAR(512) NOT NULL,
    action VARCHAR(32) NOT NULL,
    group_name VARCHAR(128) NOT NULL,
    owned BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (projection_id, resource, action, group_name)
);
