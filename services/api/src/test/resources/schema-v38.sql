ALTER TABLE data_dataset ADD COLUMN locator_json JSON NOT NULL DEFAULT '{}';

CREATE TABLE dataset_version (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_id UUID NOT NULL,
    version_no BIGINT NOT NULL,
    schema_snapshot_id UUID NOT NULL,
    status VARCHAR(32) NOT NULL,
    active_slot SMALLINT,
    data_locator_json JSON NOT NULL,
    reported_row_count BIGINT,
    checksum VARCHAR(255),
    error_summary TEXT,
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    committed_at TIMESTAMP WITH TIME ZONE,
    consumed_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_dataset_version_no UNIQUE (dataset_id, version_no),
    CONSTRAINT uk_dataset_version_active UNIQUE (dataset_id, active_slot),
    CONSTRAINT ck_dataset_version_active_slot CHECK (active_slot IS NULL OR active_slot = 1)
);

CREATE TABLE funnel_run (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    dataset_version_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    object_type_id UUID NOT NULL,
    ontology_version_id UUID NOT NULL,
    status VARCHAR(32) NOT NULL,
    active_slot SMALLINT,
    attempt_no INTEGER NOT NULL,
    heartbeat_at TIMESTAMP WITH TIME ZONE,
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    read_count BIGINT NOT NULL DEFAULT 0,
    valid_count BIGINT NOT NULL DEFAULT 0,
    rejected_count BIGINT NOT NULL DEFAULT 0,
    created_count BIGINT NOT NULL DEFAULT 0,
    updated_count BIGINT NOT NULL DEFAULT 0,
    unchanged_count BIGINT NOT NULL DEFAULT 0,
    error_code VARCHAR(128),
    error_summary TEXT,
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_funnel_run_attempt UNIQUE (dataset_version_id, mapping_id, attempt_no),
    CONSTRAINT uk_funnel_run_active UNIQUE (dataset_version_id, active_slot),
    CONSTRAINT ck_funnel_run_active_slot CHECK (active_slot IS NULL OR active_slot = 1)
);

CREATE TABLE funnel_run_object_candidate (
    id UUID PRIMARY KEY,
    funnel_run_id UUID NOT NULL,
    primary_key VARCHAR(512) NOT NULL,
    properties_json JSON NOT NULL,
    content_hash CHAR(64) NOT NULL,
    source_row_number BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_funnel_candidate_identity UNIQUE (funnel_run_id, primary_key)
);

CREATE TABLE object_record (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_type_id UUID NOT NULL,
    ontology_version_id UUID NOT NULL,
    primary_key VARCHAR(512) NOT NULL,
    base_properties JSON NOT NULL,
    effective_properties JSON NOT NULL,
    content_hash CHAR(64) NOT NULL,
    object_version BIGINT NOT NULL DEFAULT 1,
    source_version UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_record_identity UNIQUE (project_id, object_type_id, primary_key)
);

CREATE TABLE object_change_log (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    -- polymorphic reference: funnel_run(id) when source='FUNNEL', action_run(id) when source='ACTION';
    -- intentionally unconstrained (see V48__drop_object_change_log_source_run_fkey.sql)
    source_run_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    object_version BIGINT NOT NULL,
    change_type VARCHAR(32) NOT NULL,
    before_json JSON,
    after_json JSON NOT NULL,
    source VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_dataset_version_dataset_created ON dataset_version(dataset_id, created_at DESC);
CREATE INDEX idx_funnel_run_queue ON funnel_run(status, created_at);
CREATE INDEX idx_funnel_run_project_created ON funnel_run(project_id, created_at DESC);
CREATE INDEX idx_candidate_run ON funnel_run_object_candidate(funnel_run_id);
CREATE INDEX idx_object_record_page ON object_record(project_id, object_type_id, primary_key, id);
CREATE INDEX idx_change_log_source_run ON object_change_log(source_run_id);
CREATE INDEX idx_change_log_object_version ON object_change_log(object_record_id, object_version);
