ALTER TABLE pipeline_run
    DROP CONSTRAINT pipeline_run_mapping_id_fkey;

ALTER TABLE pipeline_run
    ADD CONSTRAINT fk_pipeline_run_mapping
    FOREIGN KEY (mapping_id) REFERENCES ontology_mapping(id) ON DELETE RESTRICT;

ALTER TABLE pipeline_run
    ADD CONSTRAINT ck_pipeline_output_mapping
    CHECK (run_kind <> 'OUTPUT_BATCH' OR mapping_id IS NOT NULL);

ALTER TABLE dataset_version
    ADD CONSTRAINT uq_dataset_version_pipeline_run UNIQUE (pipeline_run_id);
