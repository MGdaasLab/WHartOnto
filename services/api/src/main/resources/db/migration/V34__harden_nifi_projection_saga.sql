ALTER TABLE nifi_projection_group
    ADD COLUMN creation_status VARCHAR(16) NOT NULL DEFAULT 'NONE';

UPDATE nifi_projection_group
SET creation_status = 'APPLIED'
WHERE applied = TRUE;

ALTER TABLE nifi_projection_group
    ADD CONSTRAINT ck_nifi_projection_group_creation_status
    CHECK (creation_status IN ('NONE', 'CREATING', 'APPLIED'));

CREATE TABLE nifi_gateway_deny_recovery (
    user_id UUID NOT NULL REFERENCES user_account(id) ON DELETE CASCADE,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    reason VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error VARCHAR(1024),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, project_id, reason),
    CONSTRAINT ck_nifi_gateway_deny_recovery_status CHECK (status IN ('PENDING', 'PROCESSING'))
);

CREATE INDEX ix_nifi_gateway_deny_recovery_due
    ON nifi_gateway_deny_recovery (status, available_at);
