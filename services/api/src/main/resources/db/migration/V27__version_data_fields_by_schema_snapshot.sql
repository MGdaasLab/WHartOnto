ALTER TABLE data_field
    ADD COLUMN schema_snapshot_id UUID;

UPDATE data_field f
SET schema_snapshot_id = d.schema_snapshot_id
FROM data_dataset d
WHERE f.dataset_id = d.id
  AND f.project_id = d.project_id
  AND f.schema_snapshot_id IS NULL;

DELETE FROM data_field
WHERE schema_snapshot_id IS NULL;

ALTER TABLE data_field
    ALTER COLUMN schema_snapshot_id SET NOT NULL,
    ADD CONSTRAINT fk_data_field_schema_snapshot
        FOREIGN KEY (schema_snapshot_id) REFERENCES data_schema_snapshot(id) ON DELETE CASCADE;

ALTER TABLE data_field
    DROP CONSTRAINT uk_data_field_code;

ALTER TABLE data_field
    ADD CONSTRAINT uk_data_field_snapshot_code UNIQUE (dataset_id, schema_snapshot_id, code);

CREATE INDEX idx_data_field_snapshot ON data_field(project_id, dataset_id, schema_snapshot_id, ordinal);
