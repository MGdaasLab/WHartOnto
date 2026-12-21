ALTER TABLE pipeline_definition
    ALTER COLUMN data_source_id DROP NOT NULL,
    ALTER COLUMN dataset_id DROP NOT NULL;
