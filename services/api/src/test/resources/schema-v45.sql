CREATE TABLE ontology_mapping_draft (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    mapping_id UUID NOT NULL,
    schema_snapshot_id UUID NOT NULL,
    name VARCHAR(128) NOT NULL,
    operation_field_id UUID,
    missing_row_policy VARCHAR(32) NOT NULL DEFAULT 'RETAIN',
    source_priority INTEGER NOT NULL DEFAULT 0,
    conflict_policy VARCHAR(16) NOT NULL DEFAULT 'PRIORITY',
    rebased_from_schema_snapshot_id UUID,
    rebase_warnings_json JSON NOT NULL DEFAULT '[]',
    base_mapping_updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by UUID,
    updated_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_ontology_mapping_draft_mapping
        FOREIGN KEY (mapping_id) REFERENCES ontology_mapping(id) ON DELETE CASCADE,
    CONSTRAINT uk_ontology_mapping_draft_mapping UNIQUE (mapping_id),
    CONSTRAINT ck_ontology_mapping_draft_missing_row
        CHECK (missing_row_policy IN ('RETAIN', 'DELETE_CONTRIBUTION')),
    CONSTRAINT ck_ontology_mapping_draft_conflict
        CHECK (conflict_policy IN ('PRIORITY', 'REJECT'))
);

CREATE TABLE ontology_mapping_draft_field (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    source_field_id UUID NOT NULL,
    target_property_id UUID NOT NULL,
    field_role VARCHAR(64) NOT NULL DEFAULT 'PROPERTY',
    transform_expression TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_ontology_mapping_draft_field_parent
        FOREIGN KEY (draft_id) REFERENCES ontology_mapping_draft(id) ON DELETE CASCADE,
    CONSTRAINT uk_ontology_mapping_draft_field_property UNIQUE (draft_id, target_property_id)
);

CREATE TABLE ontology_mapping_draft_link (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    draft_id UUID NOT NULL,
    link_type_id UUID NOT NULL,
    source_field_id UUID NOT NULL,
    direction VARCHAR(16) NOT NULL,
    referenced_object_type_id UUID NOT NULL,
    referenced_identity_property_id UUID NOT NULL,
    orphan_policy VARCHAR(16) NOT NULL DEFAULT 'DEFER',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_ontology_mapping_draft_link_parent
        FOREIGN KEY (draft_id) REFERENCES ontology_mapping_draft(id) ON DELETE CASCADE,
    CONSTRAINT uk_ontology_mapping_draft_link_type UNIQUE (draft_id, link_type_id),
    CONSTRAINT ck_ontology_mapping_draft_link_direction CHECK (direction IN ('OUTGOING', 'INCOMING')),
    CONSTRAINT ck_ontology_mapping_draft_link_orphan_policy CHECK (orphan_policy IN ('DEFER'))
);
