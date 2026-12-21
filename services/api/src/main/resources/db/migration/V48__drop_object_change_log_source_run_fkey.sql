-- M4: object_change_log.source_run_id and object_link_change_log.source_run_id are
-- polymorphic references.
--
-- Rows with source = 'FUNNEL' reference funnel_run(id); rows written by action execution
-- (source = 'ACTION', including the FK-link sync path) reference action_run(id). A single
-- foreign key to funnel_run therefore rejected every action-sourced change log insert on
-- PostgreSQL (the H2 test schema mirrored both tables without the constraints, which is
-- why tests stayed green). Drop both constraints: the source discriminator column keeps
-- the reference interpretable, and referential integrity stays enforced by the writers,
-- which only persist ids they just inserted.

ALTER TABLE object_change_log
    DROP CONSTRAINT IF EXISTS object_change_log_source_run_id_fkey;

ALTER TABLE object_link_change_log
    DROP CONSTRAINT IF EXISTS object_link_change_log_source_run_id_fkey;
