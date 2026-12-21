ALTER TABLE data_dataset
    ADD COLUMN locator_json JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE dataset_version (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    dataset_id UUID NOT NULL REFERENCES data_dataset(id) ON DELETE CASCADE,
    version_no BIGINT NOT NULL,
    schema_snapshot_id UUID NOT NULL REFERENCES data_schema_snapshot(id),
    pipeline_run_id UUID REFERENCES pipeline_run(id) ON DELETE SET NULL,
    status VARCHAR(32) NOT NULL,
    active_slot SMALLINT,
    data_locator_json JSONB NOT NULL,
    reported_row_count BIGINT,
    checksum VARCHAR(255),
    error_summary TEXT,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    committed_at TIMESTAMPTZ,
    consumed_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_dataset_version_no UNIQUE (dataset_id, version_no),
    CONSTRAINT uk_dataset_version_active UNIQUE (dataset_id, active_slot),
    CONSTRAINT ck_dataset_version_active_slot CHECK (active_slot IS NULL OR active_slot = 1),
    CONSTRAINT ck_dataset_version_status CHECK (status IN ('WRITING', 'COMMITTED', 'HYDRATING', 'CONSUMED', 'ABORTED')),
    CONSTRAINT ck_dataset_version_reported_rows CHECK (reported_row_count IS NULL OR reported_row_count >= 0)
);

CREATE TABLE funnel_run (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    dataset_version_id UUID NOT NULL REFERENCES dataset_version(id) ON DELETE CASCADE,
    mapping_id UUID NOT NULL REFERENCES ontology_mapping(id),
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id),
    ontology_version_id UUID NOT NULL REFERENCES ontology_version(id),
    status VARCHAR(32) NOT NULL,
    active_slot SMALLINT,
    attempt_no INTEGER NOT NULL,
    heartbeat_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    read_count BIGINT NOT NULL DEFAULT 0,
    valid_count BIGINT NOT NULL DEFAULT 0,
    rejected_count BIGINT NOT NULL DEFAULT 0,
    created_count BIGINT NOT NULL DEFAULT 0,
    updated_count BIGINT NOT NULL DEFAULT 0,
    unchanged_count BIGINT NOT NULL DEFAULT 0,
    error_code VARCHAR(128),
    error_summary TEXT,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_funnel_run_attempt UNIQUE (dataset_version_id, mapping_id, attempt_no),
    CONSTRAINT uk_funnel_run_active UNIQUE (dataset_version_id, active_slot),
    CONSTRAINT ck_funnel_run_active_slot CHECK (active_slot IS NULL OR active_slot = 1),
    CONSTRAINT ck_funnel_run_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED'))
);

CREATE TABLE funnel_run_object_candidate (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    funnel_run_id UUID NOT NULL REFERENCES funnel_run(id) ON DELETE CASCADE,
    primary_key VARCHAR(512) NOT NULL,
    properties_json JSONB NOT NULL,
    content_hash CHAR(64) NOT NULL,
    source_row_number BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_funnel_candidate_identity UNIQUE (funnel_run_id, primary_key)
);

CREATE TABLE object_record (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id),
    ontology_version_id UUID NOT NULL REFERENCES ontology_version(id),
    primary_key VARCHAR(512) NOT NULL,
    base_properties JSONB NOT NULL,
    effective_properties JSONB NOT NULL,
    content_hash CHAR(64) NOT NULL,
    object_version BIGINT NOT NULL DEFAULT 1,
    source_version UUID NOT NULL REFERENCES dataset_version(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_record_identity UNIQUE (project_id, object_type_id, primary_key)
);

CREATE TABLE object_change_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    event_id UUID NOT NULL UNIQUE,
    source_run_id UUID NOT NULL REFERENCES funnel_run(id),
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    object_version BIGINT NOT NULL,
    change_type VARCHAR(32) NOT NULL,
    before_json JSONB,
    after_json JSONB NOT NULL,
    source VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_object_change_type CHECK (change_type IN ('CREATED', 'UPDATED'))
);

CREATE INDEX idx_dataset_version_dataset_created ON dataset_version(dataset_id, created_at DESC);
CREATE INDEX idx_funnel_run_queue ON funnel_run(status, created_at);
CREATE INDEX idx_funnel_run_project_created ON funnel_run(project_id, created_at DESC);
CREATE INDEX idx_candidate_run ON funnel_run_object_candidate(funnel_run_id);
CREATE INDEX idx_object_record_page ON object_record(project_id, object_type_id, primary_key, id);
CREATE INDEX idx_change_log_source_run ON object_change_log(source_run_id);
CREATE INDEX idx_change_log_object_version ON object_change_log(object_record_id, object_version);
