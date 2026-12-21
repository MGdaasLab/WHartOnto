CREATE TABLE ontology_link_mapping (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    link_type_id UUID NOT NULL,
    source_field_id UUID NOT NULL,
    direction VARCHAR(16) NOT NULL,
    referenced_object_type_id UUID NOT NULL,
    referenced_identity_property_id UUID NOT NULL,
    orphan_policy VARCHAR(16) NOT NULL DEFAULT 'DEFER',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_link_mapping UNIQUE (mapping_id, link_type_id, source_field_id, direction)
);

CREATE TABLE funnel_run_link_candidate (
    id UUID PRIMARY KEY,
    funnel_run_id UUID NOT NULL,
    link_mapping_id UUID NOT NULL,
    source_primary_key VARCHAR(512) NOT NULL,
    target_primary_key VARCHAR(512) NOT NULL,
    source_row_number BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_funnel_link_candidate UNIQUE (funnel_run_id, link_mapping_id, source_primary_key, target_primary_key)
);

CREATE TABLE object_link (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    link_type_id UUID NOT NULL,
    source_object_id UUID NOT NULL,
    target_object_id UUID NOT NULL,
    link_mapping_id UUID NOT NULL,
    source_version UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_object_link_semantic UNIQUE (project_id, link_type_id, source_object_id, target_object_id)
);

CREATE TABLE unresolved_object_link (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    link_mapping_id UUID NOT NULL,
    link_type_id UUID NOT NULL,
    source_object_type_id UUID NOT NULL,
    source_primary_key VARCHAR(512) NOT NULL,
    target_object_type_id UUID NOT NULL,
    target_primary_key VARCHAR(512) NOT NULL,
    source_version UUID NOT NULL,
    source_run_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    last_error VARCHAR(512),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    resolved_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_unresolved_object_link UNIQUE (link_mapping_id, source_primary_key, target_primary_key)
);

CREATE TABLE object_link_change_log (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    source_run_id UUID NOT NULL,
    object_link_id UUID NOT NULL,
    link_type_id UUID NOT NULL,
    source_object_id UUID NOT NULL,
    target_object_id UUID NOT NULL,
    change_type VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

ALTER TABLE funnel_run ADD COLUMN link_candidate_count BIGINT NOT NULL DEFAULT 0;
ALTER TABLE funnel_run ADD COLUMN link_created_count BIGINT NOT NULL DEFAULT 0;
ALTER TABLE funnel_run ADD COLUMN link_deleted_count BIGINT NOT NULL DEFAULT 0;
ALTER TABLE funnel_run ADD COLUMN link_pending_count BIGINT NOT NULL DEFAULT 0;

CREATE INDEX idx_ontology_link_mapping_parent ON ontology_link_mapping(mapping_id);
CREATE INDEX idx_ontology_link_mapping_type ON ontology_link_mapping(project_id, link_type_id);
CREATE INDEX idx_funnel_link_candidate_run ON funnel_run_link_candidate(funnel_run_id);
CREATE INDEX idx_object_link_outgoing ON object_link(project_id, source_object_id, link_type_id, target_object_id);
CREATE INDEX idx_object_link_incoming ON object_link(project_id, target_object_id, link_type_id, source_object_id);
CREATE INDEX idx_object_link_mapping_version ON object_link(link_mapping_id, source_version);
CREATE INDEX idx_unresolved_object_link_due ON unresolved_object_link(status, next_retry_at, id);
CREATE INDEX idx_unresolved_object_link_mapping_version ON unresolved_object_link(link_mapping_id, source_version);
CREATE INDEX idx_object_link_change_source_run ON object_link_change_log(source_run_id);
