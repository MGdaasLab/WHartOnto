CREATE TABLE analysis_context (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    source_type VARCHAR(32) NOT NULL,
    object_set_id UUID REFERENCES object_set(id) ON DELETE CASCADE,
    query_json JSON,
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    summary_json JSON NOT NULL,
    created_by UUID NOT NULL REFERENCES user_account(id) ON DELETE RESTRICT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now() + INTERVAL '7' DAY,
    consumed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_analysis_context_source CHECK (source_type IN ('OBJECT_SET', 'QUERY')),
    CONSTRAINT ck_analysis_context_source_payload CHECK (
        (source_type = 'OBJECT_SET' AND object_set_id IS NOT NULL AND query_json IS NULL)
        OR (source_type = 'QUERY' AND object_set_id IS NULL AND query_json IS NOT NULL)
    )
);

CREATE INDEX idx_analysis_context_project_created
    ON analysis_context(project_id, created_by, created_at DESC);

CREATE TABLE quiver_dashboard (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    object_type_id UUID NOT NULL REFERENCES ontology_object_type(id) ON DELETE RESTRICT,
    params_json JSON NOT NULL,
    cards_json JSON NOT NULL,
    owner_id UUID NOT NULL REFERENCES user_account(id) ON DELETE RESTRICT,
    visibility VARCHAR(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_quiver_dashboard_owner_name UNIQUE (project_id, owner_id, name),
    CONSTRAINT ck_quiver_dashboard_visibility CHECK (visibility IN ('PRIVATE', 'PROJECT')),
    CONSTRAINT ck_quiver_dashboard_version CHECK (version > 0)
);

CREATE INDEX idx_quiver_dashboard_project
    ON quiver_dashboard(project_id, visibility, updated_at DESC);
