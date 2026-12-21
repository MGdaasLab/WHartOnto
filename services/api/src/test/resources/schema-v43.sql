ALTER TABLE dataset_version ADD COLUMN batch_mode VARCHAR(32) NOT NULL DEFAULT 'FULL_SNAPSHOT';
ALTER TABLE dataset_version ADD COLUMN predecessor_version_id UUID;
ALTER TABLE dataset_version ADD COLUMN watermark_json JSON NOT NULL DEFAULT '{}';

ALTER TABLE ontology_mapping ADD COLUMN operation_field_id UUID;
ALTER TABLE ontology_mapping ADD COLUMN missing_row_policy VARCHAR(32) NOT NULL DEFAULT 'RETAIN';
ALTER TABLE ontology_mapping ADD COLUMN source_priority INTEGER NOT NULL DEFAULT 0;
ALTER TABLE ontology_mapping ADD COLUMN conflict_policy VARCHAR(16) NOT NULL DEFAULT 'PRIORITY';

ALTER TABLE funnel_run_object_candidate ADD COLUMN operation VARCHAR(16) NOT NULL DEFAULT 'UPSERT';
ALTER TABLE funnel_run ADD COLUMN deleted_count BIGINT NOT NULL DEFAULT 0;
ALTER TABLE object_record ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE object_change_log ALTER COLUMN after_json DROP NOT NULL;

CREATE TABLE object_source_state (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    source_primary_key VARCHAR(512) NOT NULL,
    properties_json JSON NOT NULL,
    source_version UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_priority INTEGER NOT NULL,
    conflict_policy VARCHAR(16) NOT NULL,
    last_seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_source_state UNIQUE (object_record_id, mapping_id)
);

CREATE TABLE object_property_contribution (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_record_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    property_code VARCHAR(255) NOT NULL,
    value_json JSON NOT NULL,
    source_version UUID NOT NULL,
    source_run_id UUID NOT NULL,
    source_priority INTEGER NOT NULL,
    conflict_policy VARCHAR(16) NOT NULL,
    winner BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_property_contribution UNIQUE (object_record_id, property_code, mapping_id)
);

CREATE TABLE object_link_source_state (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    object_link_id UUID NOT NULL,
    link_mapping_id UUID NOT NULL,
    source_primary_key VARCHAR(512) NOT NULL,
    target_primary_key VARCHAR(512) NOT NULL,
    source_version UUID NOT NULL,
    source_run_id UUID NOT NULL,
    last_seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_link_source_state UNIQUE (object_link_id, link_mapping_id)
);
