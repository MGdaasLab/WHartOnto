ALTER TABLE funnel_run ADD COLUMN published_offset BIGINT NOT NULL DEFAULT 0;

ALTER TABLE dataset_version ADD COLUMN last_published_offset BIGINT NOT NULL DEFAULT 0;
