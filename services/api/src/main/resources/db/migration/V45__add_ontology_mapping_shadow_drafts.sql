CREATE TABLE ontology_mapping_draft (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    mapping_id UUID NOT NULL REFERENCES ontology_mapping(id) ON DELETE CASCADE,
    schema_snapshot_id UUID NOT NULL REFERENCES data_schema_snapshot(id) ON DELETE RESTRICT,
    name VARCHAR(128) NOT NULL,
    operation_field_id UUID REFERENCES data_field(id) ON DELETE RESTRICT,
    missing_row_policy VARCHAR(32) NOT NULL DEFAULT 'RETAIN',
    source_priority INTEGER NOT NULL DEFAULT 0,
    conflict_policy VARCHAR(16) NOT NULL DEFAULT 'PRIORITY',
    rebased_from_schema_snapshot_id UUID REFERENCES data_schema_snapshot(id) ON DELETE RESTRICT,
    rebase_warnings_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    base_mapping_updated_at TIMESTAMPTZ NOT NULL,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    updated_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_mapping_draft_mapping UNIQUE (mapping_id),
    CONSTRAINT ck_ontology_mapping_draft_missing_row
        CHECK (missing_row_policy IN ('RETAIN', 'DELETE_CONTRIBUTION')),
    CONSTRAINT ck_ontology_mapping_draft_conflict
        CHECK (conflict_policy IN ('PRIORITY', 'REJECT'))
);

CREATE TABLE ontology_mapping_draft_field (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    draft_id UUID NOT NULL REFERENCES ontology_mapping_draft(id) ON DELETE CASCADE,
    source_field_id UUID NOT NULL REFERENCES data_field(id) ON DELETE RESTRICT,
    target_property_id UUID NOT NULL REFERENCES ontology_property(id) ON DELETE RESTRICT,
    field_role VARCHAR(64) NOT NULL DEFAULT 'PROPERTY',
    transform_expression TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_mapping_draft_field_property UNIQUE (draft_id, target_property_id)
);

CREATE TABLE ontology_mapping_draft_link (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    draft_id UUID NOT NULL REFERENCES ontology_mapping_draft(id) ON DELETE CASCADE,
    link_type_id UUID NOT NULL REFERENCES ontology_link_type(id) ON DELETE RESTRICT,
    source_field_id UUID NOT NULL REFERENCES data_field(id) ON DELETE RESTRICT,
    direction VARCHAR(16) NOT NULL,
    referenced_object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    referenced_identity_property_id UUID NOT NULL REFERENCES ontology_property(id) ON DELETE RESTRICT,
    orphan_policy VARCHAR(16) NOT NULL DEFAULT 'DEFER',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_mapping_draft_link_type UNIQUE (draft_id, link_type_id),
    CONSTRAINT ck_ontology_mapping_draft_link_direction CHECK (direction IN ('OUTGOING', 'INCOMING')),
    CONSTRAINT ck_ontology_mapping_draft_link_orphan_policy CHECK (orphan_policy IN ('DEFER'))
);

CREATE INDEX idx_ontology_mapping_draft_project_mapping
    ON ontology_mapping_draft(project_id, mapping_id);
CREATE INDEX idx_ontology_mapping_draft_field_parent
    ON ontology_mapping_draft_field(draft_id);
CREATE INDEX idx_ontology_mapping_draft_link_parent
    ON ontology_mapping_draft_link(draft_id);
CREATE INDEX idx_funnel_run_link_candidate_mapping
    ON funnel_run_link_candidate(link_mapping_id);
