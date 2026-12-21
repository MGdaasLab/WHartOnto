CREATE TABLE pipeline_workspace (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    engine VARCHAR(64) NOT NULL DEFAULT 'NIFI',
    external_workspace_id VARCHAR(255) NOT NULL,
    external_canvas_url VARCHAR(512),
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_workspace_project_engine UNIQUE (project_id, engine)
);

ALTER TABLE pipeline_definition
    ADD COLUMN engine VARCHAR(64) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN description TEXT,
    ADD COLUMN external_process_group_id VARCHAR(255),
    ADD COLUMN external_canvas_url VARCHAR(512),
    ADD COLUMN output_location_json JSONB NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE pipeline_output_schema (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    pipeline_id UUID NOT NULL REFERENCES pipeline_definition(id) ON DELETE CASCADE,
    version_no INTEGER NOT NULL,
    schema_fingerprint VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    compatibility_status VARCHAR(32) NOT NULL DEFAULT 'UNKNOWN',
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    CONSTRAINT uk_pipeline_output_schema_version UNIQUE (pipeline_id, version_no)
);

CREATE TABLE pipeline_output_field (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    output_schema_id UUID NOT NULL REFERENCES pipeline_output_schema(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64) NOT NULL,
    nullable BOOLEAN NOT NULL DEFAULT true,
    field_path VARCHAR(512),
    ordinal INTEGER NOT NULL DEFAULT 0,
    semantic_role VARCHAR(64) NOT NULL DEFAULT 'PROPERTY',
    field_fingerprint VARCHAR(128) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_pipeline_output_field_code UNIQUE (output_schema_id, code)
);

CREATE TABLE pipeline_runtime_status_snapshot (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    pipeline_id UUID NOT NULL REFERENCES pipeline_definition(id) ON DELETE CASCADE,
    external_status VARCHAR(64) NOT NULL,
    bulletins_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    provenance_summary_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    captured_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE ontology_mapping
    ADD COLUMN mapping_source_type VARCHAR(64) NOT NULL DEFAULT 'LEGACY_DATASET_FIELD',
    ADD COLUMN pipeline_output_schema_id UUID REFERENCES pipeline_output_schema(id) ON DELETE CASCADE;

ALTER TABLE ontology_mapping_field
    ADD COLUMN source_output_field_id UUID REFERENCES pipeline_output_field(id) ON DELETE CASCADE;

ALTER TABLE ontology_mapping
    ALTER COLUMN dataset_id DROP NOT NULL,
    ALTER COLUMN schema_snapshot_id DROP NOT NULL;

ALTER TABLE ontology_mapping_field
    ALTER COLUMN source_field_id DROP NOT NULL;

CREATE INDEX idx_pipeline_workspace_project ON pipeline_workspace(project_id, engine);
CREATE INDEX idx_pipeline_definition_external_group ON pipeline_definition(project_id, engine, external_process_group_id);
CREATE INDEX idx_pipeline_output_schema_pipeline_status ON pipeline_output_schema(pipeline_id, status);
CREATE INDEX idx_pipeline_output_field_schema ON pipeline_output_field(output_schema_id, ordinal);
CREATE INDEX idx_runtime_status_pipeline_captured ON pipeline_runtime_status_snapshot(pipeline_id, captured_at DESC);
