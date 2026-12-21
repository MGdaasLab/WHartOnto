CREATE UNIQUE INDEX uk_pipeline_definition_external_process_group
    ON pipeline_definition(project_id, engine, external_process_group_id);
