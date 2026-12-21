CREATE TABLE data_source (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    code VARCHAR(64) NOT NULL,
    type VARCHAR(64) NOT NULL,
    engine VARCHAR(64) NOT NULL,
    config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    external_ref_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_source_code UNIQUE (project_id, code)
);

CREATE TABLE data_source_secret (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    data_source_id UUID NOT NULL REFERENCES data_source(id) ON DELETE CASCADE,
    secret_key VARCHAR(128) NOT NULL,
    secret_ref VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_source_secret_key UNIQUE (data_source_id, secret_key)
);

CREATE TABLE data_schema_snapshot (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    data_source_id UUID NOT NULL REFERENCES data_source(id) ON DELETE CASCADE,
    snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE data_dataset (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    data_source_id UUID NOT NULL REFERENCES data_source(id) ON DELETE CASCADE,
    schema_snapshot_id UUID REFERENCES data_schema_snapshot(id) ON DELETE SET NULL,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    dataset_type VARCHAR(64) NOT NULL DEFAULT 'TABLE',
    external_name VARCHAR(255) NOT NULL,
    sync_mode VARCHAR(64) NOT NULL DEFAULT 'FULL_REFRESH',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_dataset_code UNIQUE (project_id, data_source_id, code)
);

CREATE TABLE data_field (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    dataset_id UUID NOT NULL REFERENCES data_dataset(id) ON DELETE CASCADE,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    data_type VARCHAR(64) NOT NULL,
    nullable BOOLEAN NOT NULL DEFAULT true,
    ordinal INTEGER NOT NULL DEFAULT 0,
    raw_type VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_data_field_code UNIQUE (dataset_id, code)
);

CREATE TABLE ontology_mapping (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    dataset_id UUID NOT NULL REFERENCES data_dataset(id) ON DELETE CASCADE,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    schema_snapshot_id UUID NOT NULL REFERENCES data_schema_snapshot(id) ON DELETE CASCADE,
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE ontology_mapping_field (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    mapping_id UUID NOT NULL REFERENCES ontology_mapping(id) ON DELETE CASCADE,
    source_field_id UUID NOT NULL REFERENCES data_field(id) ON DELETE CASCADE,
    target_property_id UUID NOT NULL REFERENCES ontology_property(id) ON DELETE CASCADE,
    field_role VARCHAR(64) NOT NULL DEFAULT 'PROPERTY',
    transform_expression TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_mapping_field_property UNIQUE (mapping_id, target_property_id)
);

CREATE TABLE pipeline_definition (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    data_source_id UUID NOT NULL REFERENCES data_source(id) ON DELETE CASCADE,
    dataset_id UUID NOT NULL REFERENCES data_dataset(id) ON DELETE CASCADE,
    mapping_id UUID REFERENCES ontology_mapping(id) ON DELETE SET NULL,
    name VARCHAR(128) NOT NULL,
    sync_mode VARCHAR(64) NOT NULL DEFAULT 'FULL_REFRESH',
    schedule_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    created_by UUID REFERENCES user_account(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE pipeline_run (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    pipeline_id UUID NOT NULL REFERENCES pipeline_definition(id) ON DELETE CASCADE,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    external_run_id VARCHAR(255),
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    row_count BIGINT NOT NULL DEFAULT 0,
    error_summary TEXT
);

CREATE TABLE pipeline_run_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    pipeline_run_id UUID NOT NULL REFERENCES pipeline_run(id) ON DELETE CASCADE,
    level VARCHAR(32) NOT NULL DEFAULT 'INFO',
    message TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE staging_dataset (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    pipeline_run_id UUID NOT NULL REFERENCES pipeline_run(id) ON DELETE CASCADE,
    dataset_id UUID NOT NULL REFERENCES data_dataset(id) ON DELETE CASCADE,
    physical_name VARCHAR(255) NOT NULL,
    schema_snapshot_id UUID NOT NULL REFERENCES data_schema_snapshot(id) ON DELETE CASCADE,
    row_count BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE lineage_edge (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    source_node_type VARCHAR(64) NOT NULL,
    source_node_id VARCHAR(128) NOT NULL,
    target_node_type VARCHAR(64) NOT NULL,
    target_node_id VARCHAR(128) NOT NULL,
    edge_type VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_data_source_project_status ON data_source(project_id, status);
CREATE INDEX idx_data_schema_snapshot_source ON data_schema_snapshot(data_source_id, created_at DESC);
CREATE INDEX idx_data_dataset_source ON data_dataset(project_id, data_source_id);
CREATE INDEX idx_data_field_dataset ON data_field(dataset_id, ordinal);
CREATE INDEX idx_ontology_mapping_project_status ON ontology_mapping(project_id, status);
CREATE INDEX idx_pipeline_definition_project_status ON pipeline_definition(project_id, status);
CREATE INDEX idx_pipeline_run_pipeline ON pipeline_run(pipeline_id, started_at DESC);
CREATE INDEX idx_pipeline_run_log_run_created ON pipeline_run_log(pipeline_run_id, created_at ASC);
CREATE INDEX idx_staging_dataset_run ON staging_dataset(pipeline_run_id);
CREATE INDEX idx_lineage_edge_source ON lineage_edge(project_id, source_node_type, source_node_id);
CREATE INDEX idx_lineage_edge_target ON lineage_edge(project_id, target_node_type, target_node_id);

INSERT INTO menu_item (
    project_id,
    item_key,
    label,
    path,
    icon,
    icon_key,
    group_key,
    group_label,
    group_sort_order,
    enabled,
    fixed,
    sort_order
)
SELECT
    p.id,
    m.item_key,
    m.label,
    m.path,
    m.icon_key,
    m.icon_key,
    'data',
    '数据',
    20,
    true,
    false,
    m.sort_order
FROM project p
CROSS JOIN (VALUES
    ('data-sources', '数据源', '/data-sources', 'database', 10),
    ('mapping', '多源映射', '/mapping', 'mapping', 20),
    ('pipelines', '管道构建', '/pipelines', 'pipeline', 30),
    ('lineage', '数据血缘', '/lineage', 'lineage', 40)
) AS m(item_key, label, path, icon_key, sort_order)
ON CONFLICT (project_id, item_key) DO UPDATE
SET
    label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = true,
    fixed = false,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();
