ALTER TABLE dataset_version
    ADD COLUMN batch_mode VARCHAR(32) NOT NULL DEFAULT 'FULL_SNAPSHOT',
    ADD COLUMN predecessor_version_id UUID REFERENCES dataset_version(id) ON DELETE RESTRICT,
    ADD COLUMN watermark_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD CONSTRAINT ck_dataset_version_batch_mode
        CHECK (batch_mode IN ('FULL_SNAPSHOT', 'UPSERT_DELTA'));

ALTER TABLE ontology_mapping
    ADD COLUMN operation_field_id UUID REFERENCES data_field(id) ON DELETE RESTRICT,
    ADD COLUMN missing_row_policy VARCHAR(32) NOT NULL DEFAULT 'RETAIN',
    ADD COLUMN source_priority INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN conflict_policy VARCHAR(16) NOT NULL DEFAULT 'PRIORITY',
    ADD CONSTRAINT ck_mapping_missing_row_policy
        CHECK (missing_row_policy IN ('RETAIN', 'DELETE_CONTRIBUTION')),
    ADD CONSTRAINT ck_mapping_conflict_policy
        CHECK (conflict_policy IN ('PRIORITY', 'REJECT'));

ALTER TABLE funnel_run_object_candidate
    ADD COLUMN operation VARCHAR(16) NOT NULL DEFAULT 'UPSERT',
    ADD CONSTRAINT ck_funnel_candidate_operation CHECK (operation IN ('UPSERT', 'DELETE'));

ALTER TABLE funnel_run
    ADD COLUMN deleted_count BIGINT NOT NULL DEFAULT 0;

ALTER TABLE object_record
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE object_change_log
    ALTER COLUMN after_json DROP NOT NULL,
    DROP CONSTRAINT ck_object_change_type,
    ADD CONSTRAINT ck_object_change_type CHECK (change_type IN ('CREATED', 'UPDATED', 'DELETED'));

CREATE TABLE object_source_state (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    mapping_id UUID NOT NULL REFERENCES ontology_mapping(id) ON DELETE RESTRICT,
    source_primary_key VARCHAR(512) NOT NULL,
    properties_json JSONB NOT NULL,
    source_version UUID NOT NULL REFERENCES dataset_version(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL REFERENCES funnel_run(id) ON DELETE RESTRICT,
    source_priority INTEGER NOT NULL,
    conflict_policy VARCHAR(16) NOT NULL,
    last_seen_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_source_state UNIQUE (object_record_id, mapping_id),
    CONSTRAINT ck_object_source_conflict_policy CHECK (conflict_policy IN ('PRIORITY', 'REJECT'))
);

CREATE TABLE object_property_contribution (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_record_id UUID NOT NULL REFERENCES object_record(id) ON DELETE CASCADE,
    mapping_id UUID NOT NULL REFERENCES ontology_mapping(id) ON DELETE RESTRICT,
    property_code VARCHAR(255) NOT NULL,
    value_json JSONB NOT NULL,
    source_version UUID NOT NULL REFERENCES dataset_version(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL REFERENCES funnel_run(id) ON DELETE RESTRICT,
    source_priority INTEGER NOT NULL,
    conflict_policy VARCHAR(16) NOT NULL,
    winner BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_property_contribution UNIQUE (object_record_id, property_code, mapping_id),
    CONSTRAINT ck_property_contribution_conflict_policy CHECK (conflict_policy IN ('PRIORITY', 'REJECT'))
);

CREATE TABLE object_link_source_state (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    object_link_id UUID NOT NULL REFERENCES object_link(id) ON DELETE CASCADE,
    link_mapping_id UUID NOT NULL REFERENCES ontology_link_mapping(id) ON DELETE RESTRICT,
    source_primary_key VARCHAR(512) NOT NULL,
    target_primary_key VARCHAR(512) NOT NULL,
    source_version UUID NOT NULL REFERENCES dataset_version(id) ON DELETE RESTRICT,
    source_run_id UUID NOT NULL REFERENCES funnel_run(id) ON DELETE RESTRICT,
    last_seen_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_link_source_state UNIQUE (object_link_id, link_mapping_id)
);

CREATE INDEX idx_dataset_version_predecessor ON dataset_version(predecessor_version_id);
CREATE INDEX idx_object_source_mapping_version ON object_source_state(mapping_id, source_version);
CREATE INDEX idx_object_property_lineage ON object_property_contribution(project_id, object_record_id, property_code);
CREATE INDEX idx_object_property_mapping_version ON object_property_contribution(mapping_id, source_version);
CREATE INDEX idx_object_link_source_mapping_version ON object_link_source_state(link_mapping_id, source_version);
