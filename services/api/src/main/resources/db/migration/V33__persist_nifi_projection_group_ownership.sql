ALTER TABLE nifi_projection ADD COLUMN project_id UUID REFERENCES project(id);
ALTER TABLE nifi_projection ADD COLUMN process_group_id VARCHAR(512);

UPDATE nifi_projection projection
SET project_id = workspace.project_id,
    process_group_id = workspace.external_workspace_id
FROM pipeline_workspace workspace
WHERE workspace.id = projection.workspace_id;

ALTER TABLE nifi_projection ALTER COLUMN project_id SET NOT NULL;
ALTER TABLE nifi_projection ALTER COLUMN workspace_id DROP NOT NULL;
ALTER TABLE nifi_projection DROP CONSTRAINT nifi_projection_workspace_id_fkey;
ALTER TABLE nifi_projection
    ADD CONSTRAINT nifi_projection_workspace_id_fkey
    FOREIGN KEY (workspace_id) REFERENCES pipeline_workspace(id) ON DELETE SET NULL;
ALTER TABLE nifi_projection DROP CONSTRAINT uq_nifi_projection_workspace;
ALTER TABLE nifi_projection ADD CONSTRAINT uq_nifi_projection_project UNIQUE (project_id);

CREATE TABLE nifi_projection_group (
    projection_id UUID NOT NULL REFERENCES nifi_projection(id) ON DELETE CASCADE,
    group_name VARCHAR(128) NOT NULL,
    owned BOOLEAN NOT NULL DEFAULT TRUE,
    desired BOOLEAN NOT NULL DEFAULT TRUE,
    applied BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (projection_id, group_name)
);
