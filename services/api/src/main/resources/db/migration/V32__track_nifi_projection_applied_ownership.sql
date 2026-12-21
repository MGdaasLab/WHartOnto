ALTER TABLE nifi_projection_member ADD COLUMN desired BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE nifi_projection_member ADD COLUMN applied BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE nifi_projection_policy ADD COLUMN desired BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE nifi_projection_policy ADD COLUMN applied BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE nifi_projection_member member
SET applied = TRUE
WHERE EXISTS (
    SELECT 1 FROM nifi_projection projection
    WHERE projection.id = member.projection_id
      AND projection.applied_version >= projection.desired_version
      AND projection.status = 'READY'
);

UPDATE nifi_projection_policy policy
SET applied = TRUE
WHERE EXISTS (
    SELECT 1 FROM nifi_projection projection
    WHERE projection.id = policy.projection_id
      AND projection.applied_version >= projection.desired_version
      AND projection.status = 'READY'
);
