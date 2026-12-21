ALTER TABLE nifi_gateway_deny_recovery
    ADD COLUMN deny_generation UUID,
    ADD COLUMN deny_created_at TIMESTAMP WITH TIME ZONE;

DELETE FROM nifi_gateway_deny_recovery;

ALTER TABLE nifi_gateway_deny_recovery
    ALTER COLUMN deny_generation SET NOT NULL,
    ALTER COLUMN deny_created_at SET NOT NULL;
