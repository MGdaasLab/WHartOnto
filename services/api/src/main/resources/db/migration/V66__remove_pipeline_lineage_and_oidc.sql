-- Remove retired sidebar menu items for pipelines and lineage
DELETE FROM system_menu_item
WHERE item_key IN ('pipelines', 'lineage');

-- Detach dataset_version from retired pipeline_run provenance
ALTER TABLE dataset_version
    DROP CONSTRAINT IF EXISTS uq_dataset_version_pipeline_run;

ALTER TABLE dataset_version
    DROP COLUMN IF EXISTS pipeline_run_id;

-- Drop NiFi projection, gateway deny recovery, and pipeline run/staging tables
DROP TABLE IF EXISTS nifi_gateway_deny_recovery;
DROP TABLE IF EXISTS nifi_projection_policy;
DROP TABLE IF EXISTS nifi_projection_member;
DROP TABLE IF EXISTS nifi_projection_group;
DROP TABLE IF EXISTS nifi_projection;
DROP TABLE IF EXISTS pipeline_runtime_status_snapshot;
DROP TABLE IF EXISTS staging_dataset;
DROP TABLE IF EXISTS pipeline_run_log;
DROP TABLE IF EXISTS pipeline_run;

-- Clean up runtime artifacts referencing retired pipeline-output or dataset-less mappings
DELETE FROM object_link_source_state
WHERE link_mapping_id IN (
    SELECT id FROM ontology_link_mapping
    WHERE mapping_id IN (
        SELECT id FROM ontology_mapping
        WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
    )
)
OR source_run_id IN (
    SELECT id FROM funnel_run
    WHERE mapping_id IN (
        SELECT id FROM ontology_mapping
        WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
    )
);

DELETE FROM object_link
WHERE link_mapping_id IN (
    SELECT id FROM ontology_link_mapping
    WHERE mapping_id IN (
        SELECT id FROM ontology_mapping
        WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
    )
);

DELETE FROM funnel_run_link_candidate
WHERE link_mapping_id IN (
    SELECT id FROM ontology_link_mapping
    WHERE mapping_id IN (
        SELECT id FROM ontology_mapping
        WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
    )
);

DELETE FROM object_property_contribution
WHERE mapping_id IN (
    SELECT id FROM ontology_mapping
    WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
);

DELETE FROM object_source_state
WHERE mapping_id IN (
    SELECT id FROM ontology_mapping
    WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
);

DELETE FROM funnel_run
WHERE mapping_id IN (
    SELECT id FROM ontology_mapping
    WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL
);

DELETE FROM ontology_mapping
WHERE mapping_source_type = 'PIPELINE_OUTPUT_SCHEMA' OR dataset_id IS NULL;

DELETE FROM ontology_mapping_field
WHERE source_field_id IS NULL;

ALTER TABLE ontology_mapping_field
    DROP COLUMN IF EXISTS source_output_field_id,
    ALTER COLUMN source_field_id SET NOT NULL;

ALTER TABLE ontology_mapping
    DROP COLUMN IF EXISTS pipeline_output_schema_id,
    DROP COLUMN IF EXISTS mapping_source_type,
    ALTER COLUMN dataset_id SET NOT NULL;

-- Drop remaining pipeline definition/workspace/output-schema and lineage tables
DROP TABLE IF EXISTS pipeline_output_field;
DROP TABLE IF EXISTS pipeline_output_schema;
DROP TABLE IF EXISTS pipeline_definition;
DROP TABLE IF EXISTS pipeline_workspace;
DROP TABLE IF EXISTS lineage_edge;

-- Remove external OIDC identity bindings, role assignments, and user_account OIDC columns
DELETE FROM system_role_assignment
WHERE role_source = 'OIDC';

DELETE FROM user_identity
WHERE identity_type = 'OIDC';

UPDATE auth_runtime_state
SET active_strategy = 'LOCAL',
    auth_epoch = auth_epoch + 1,
    updated_at = CURRENT_TIMESTAMP
WHERE active_strategy <> 'LOCAL';

DROP INDEX IF EXISTS uq_user_identity_oidc_subject;

ALTER TABLE user_identity
    DROP CONSTRAINT IF EXISTS ck_user_identity_type;

ALTER TABLE user_identity
    ADD CONSTRAINT ck_user_identity_type CHECK (identity_type IN ('LOCAL', 'LDAP'));

ALTER TABLE user_account
    DROP CONSTRAINT IF EXISTS uq_user_account_oidc_identity;

DROP INDEX IF EXISTS uq_user_account_oidc_identity;

ALTER TABLE user_account
    DROP COLUMN IF EXISTS oidc_subject,
    DROP COLUMN IF EXISTS oidc_issuer;
