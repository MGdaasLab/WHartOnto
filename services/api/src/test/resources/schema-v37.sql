ALTER TABLE data_source
    ADD COLUMN config_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE data_source_secret
    ALTER COLUMN secret_ref CHARACTER LARGE OBJECT;

ALTER TABLE data_source_secret
    ADD COLUMN secret_format VARCHAR(32) NOT NULL DEFAULT 'AES_GCM_V1';

ALTER TABLE data_source_secret
    ADD COLUMN key_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE data_source_secret
    ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now();
