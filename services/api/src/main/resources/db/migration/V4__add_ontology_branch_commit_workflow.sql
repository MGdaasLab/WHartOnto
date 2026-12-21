CREATE TABLE ontology_branch (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    base_version_id UUID REFERENCES ontology_version(id) ON DELETE SET NULL,
    base_version_no INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    created_by UUID REFERENCES user_account(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uk_ontology_branch_open_name
    ON ontology_branch(project_id, name)
    WHERE status IN ('OPEN', 'SUBMITTED');

CREATE INDEX idx_ontology_branch_project_status
    ON ontology_branch(project_id, status, updated_at DESC);

CREATE TABLE ontology_commit (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    branch_id UUID NOT NULL REFERENCES ontology_branch(id) ON DELETE CASCADE,
    commit_no INTEGER NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    diff_json JSONB NOT NULL,
    created_by UUID REFERENCES user_account(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_ontology_commit_no UNIQUE (branch_id, commit_no),
    CONSTRAINT ck_ontology_commit_diff_has_changes CHECK (
        jsonb_typeof(diff_json -> 'changes') = 'array'
        AND jsonb_array_length(diff_json -> 'changes') > 0
    )
);

CREATE INDEX idx_ontology_commit_branch_no
    ON ontology_commit(branch_id, commit_no ASC);

ALTER TABLE ontology_proposal
    ADD COLUMN branch_id UUID REFERENCES ontology_branch(id) ON DELETE SET NULL,
    ADD COLUMN target_branch VARCHAR(64) NOT NULL DEFAULT 'main',
    ADD COLUMN base_version_no INTEGER NOT NULL DEFAULT 0;

CREATE INDEX idx_ontology_proposal_branch
    ON ontology_proposal(branch_id);
