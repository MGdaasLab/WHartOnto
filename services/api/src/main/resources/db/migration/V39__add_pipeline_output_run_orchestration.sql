ALTER TABLE pipeline_run
    ADD COLUMN run_kind VARCHAR(32) NOT NULL DEFAULT 'EXECUTION',
    ADD COLUMN mapping_id UUID REFERENCES ontology_mapping(id) ON DELETE SET NULL;

ALTER TABLE pipeline_run
    ADD CONSTRAINT ck_pipeline_run_kind
    CHECK (run_kind IN ('EXECUTION', 'OUTPUT_BATCH'));

CREATE INDEX idx_pipeline_run_output_history
    ON pipeline_run(project_id, pipeline_id, run_kind, started_at DESC);
