package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.runtime.model.ObjectChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectPropertyContribution;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.ObjectSourceState;
import com.mgdaas.whartonto.runtime.search.ObjectSearchOutboxEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * JDBC batch writer for the Funnel publication fast path (WHONTO-113).
 *
 * <p>Bypasses MyBatis deliberately: per-row mapper round trips are the dominant cost of
 * large first loads. This writer batches inserts for the tables written per new object.
 * PostgreSQL benefits most from {@code reWriteBatchedInserts=true} on the JDBC URL
 * (the driver rewrites batched inserts into multi-value statements); the writer is
 * correct without it, only slower.
 *
 * <p>Inserts use {@code ON CONFLICT DO NOTHING} so that retry-after-partial-publication
 * stays idempotent: rows committed by a previous attempt are skipped instead of
 * duplicated, preserving the semantics previously guaranteed by the single-transaction
 * design.
 */
@Repository
public class RuntimeBatchWriter {
    private final JdbcTemplate jdbcTemplate;
    private final com.mgdaas.whartonto.runtime.mapper.RuntimeMapper runtimeMapper;
    private final int subBatchSize;

    public RuntimeBatchWriter(
            JdbcTemplate jdbcTemplate,
            com.mgdaas.whartonto.runtime.mapper.RuntimeMapper runtimeMapper,
            @Value("${whartonto.runtime.funnel.batch-insert-size:500}") int subBatchSize
    ) {
        if (subBatchSize < 1 || subBatchSize > 5000) {
            throw new IllegalArgumentException("Batch insert size must be from 1 through 5000");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.runtimeMapper = runtimeMapper;
        this.subBatchSize = subBatchSize;
    }

    /** Inserts new object records; returns the number of rows actually inserted. */
    public int insertObjectRecords(List<ObjectRecord> records) {
        if (records.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO object_record ("
                + "id, project_id, object_type_id, ontology_version_id, primary_key,"
                + " base_properties, effective_properties, content_hash, object_version,"
                + " source_version, created_at, updated_at, deleted_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING";
        int[] results = batch(sql, records, (ps, record) -> {
            setUuid(ps, 1, record.getId());
            setUuid(ps, 2, record.getProjectId());
            setUuid(ps, 3, record.getObjectTypeId());
            setUuid(ps, 4, record.getOntologyVersionId());
            ps.setString(5, record.getPrimaryKey());
            setJson(ps, 6, record.getBaseProperties());
            setJson(ps, 7, record.getEffectiveProperties());
            ps.setString(8, record.getContentHash());
            ps.setLong(9, record.getObjectVersion());
            setUuid(ps, 10, record.getSourceVersion());
            setTimestamp(ps, 11, record.getCreatedAt());
            setTimestamp(ps, 12, record.getUpdatedAt());
            setTimestamp(ps, 13, record.getDeletedAt());
        });
        return countApplied(results);
    }

    /** Upserts object source states (one per record x mapping). */
    public void upsertObjectSourceStates(List<ObjectSourceState> states) {
        if (states.isEmpty()) {
            return;
        }
        // H2 (test) does not accept ON CONFLICT ... DO UPDATE with EXCLUDED; route by
        // database product to the dialect each engine supports. PostgreSQL is the
        // production path.
        boolean postgres = isPostgres();
        String sql = postgres ? PG_UPSERT_SOURCE_STATE : H2_UPSERT_SOURCE_STATE;
        for (List<ObjectSourceState> slice : partition(states)) {
            if (postgres) {
                jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, state) -> fillSourceState(ps, state));
            } else {
                for (ObjectSourceState state : slice) {
                    jdbcTemplate.update(con -> {
                        PreparedStatement ps = con.prepareStatement(sql);
                        fillSourceState(ps, state);
                        return ps;
                    });
                }
            }
        }
    }

    private static final String PG_UPSERT_SOURCE_STATE =
            "INSERT INTO object_source_state ("
                    + "id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,"
                    + " source_version, source_run_id, source_priority, conflict_policy,"
                    + " last_seen_at, created_at, updated_at"
                    + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                    + " ON CONFLICT (object_record_id, mapping_id) DO UPDATE SET"
                    + " source_primary_key = EXCLUDED.source_primary_key,"
                    + " properties_json = EXCLUDED.properties_json,"
                    + " source_version = EXCLUDED.source_version,"
                    + " source_run_id = EXCLUDED.source_run_id,"
                    + " source_priority = EXCLUDED.source_priority,"
                    + " conflict_policy = EXCLUDED.conflict_policy,"
                    + " last_seen_at = EXCLUDED.last_seen_at,"
                    + " updated_at = EXCLUDED.updated_at";

    private static final String H2_UPSERT_SOURCE_STATE =
            "MERGE INTO object_source_state AS target"
                    + " USING (VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)) AS source ("
                    + " id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,"
                    + " source_version, source_run_id, source_priority, conflict_policy,"
                    + " last_seen_at, created_at, updated_at"
                    + ")"
                    + " ON target.object_record_id = source.object_record_id AND target.mapping_id = source.mapping_id"
                    + " WHEN MATCHED THEN UPDATE SET"
                    + " source_primary_key = source.source_primary_key,"
                    + " properties_json = source.properties_json,"
                    + " source_version = source.source_version,"
                    + " source_run_id = source.source_run_id,"
                    + " source_priority = source.source_priority,"
                    + " conflict_policy = source.conflict_policy,"
                    + " last_seen_at = source.last_seen_at,"
                    + " updated_at = source.updated_at"
                    + " WHEN NOT MATCHED THEN INSERT ("
                    + " id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,"
                    + " source_version, source_run_id, source_priority, conflict_policy,"
                    + " last_seen_at, created_at, updated_at"
                    + ") VALUES ("
                    + " source.id, source.project_id, source.object_record_id, source.mapping_id,"
                    + " source.source_primary_key, source.properties_json, source.source_version,"
                    + " source.source_run_id, source.source_priority, source.conflict_policy,"
                    + " source.last_seen_at, source.created_at, source.updated_at"
                    + ")";

    private static void fillSourceState(PreparedStatement ps, ObjectSourceState state) throws SQLException {
        setUuid(ps, 1, state.getId());
        setUuid(ps, 2, state.getProjectId());
        setUuid(ps, 3, state.getObjectRecordId());
        setUuid(ps, 4, state.getMappingId());
        ps.setString(5, state.getSourcePrimaryKey());
        setJson(ps, 6, state.getPropertiesJson());
        setUuid(ps, 7, state.getSourceVersion());
        setUuid(ps, 8, state.getSourceRunId());
        ps.setInt(9, state.getSourcePriority());
        ps.setString(10, state.getConflictPolicy());
        setTimestamp(ps, 11, state.getLastSeenAt());
        setTimestamp(ps, 12, state.getCreatedAt());
        setTimestamp(ps, 13, state.getUpdatedAt());
    }

    private boolean isPostgres() {
        // H2 in MODE=PostgreSQL can report a PostgreSQL-like product name in some
        // configurations, so probe the driver class instead: it is unambiguous.
        return jdbcTemplate.execute((java.sql.Connection con) -> {
            try {
                return con.getMetaData().getDriverName() != null
                        && con.getMetaData().getDriverName().toLowerCase().contains("postgresql");
            } catch (SQLException exception) {
                return false;
            }
        });
    }

    /**
     * Inserts property contributions (rows = objects x properties). Highest-volume
     * table of the fast path: builds one multi-value statement per sub-batch to keep
     * the statement count low regardless of driver rewrite support.
     */
    public int insertObjectPropertyContributions(List<ObjectPropertyContribution> contributions) {
        if (contributions.isEmpty()) {
            return 0;
        }
        int inserted = 0;
        String valuesRow = "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        for (List<ObjectPropertyContribution> slice : partition(contributions)) {
            StringBuilder sql = new StringBuilder(
                    "INSERT INTO object_property_contribution ("
                            + "id, project_id, object_record_id, mapping_id, property_code, value_json,"
                            + " source_version, source_run_id, source_priority, conflict_policy, winner,"
                            + " created_at, updated_at) VALUES ");
            for (int i = 0; i < slice.size(); i++) {
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append(valuesRow);
            }
            final List<ObjectPropertyContribution> rows = slice;
            Integer applied = jdbcTemplate.update(sql.toString(), (ps) -> {
                int index = 1;
                for (ObjectPropertyContribution c : rows) {
                    setUuid(ps, index++, c.getId());
                    setUuid(ps, index++, c.getProjectId());
                    setUuid(ps, index++, c.getObjectRecordId());
                    setUuid(ps, index++, c.getMappingId());
                    ps.setString(index++, c.getPropertyCode());
                    setJson(ps, index++, c.getValueJson());
                    setUuid(ps, index++, c.getSourceVersion());
                    setUuid(ps, index++, c.getSourceRunId());
                    ps.setInt(index++, c.getSourcePriority());
                    ps.setString(index++, c.getConflictPolicy());
                    ps.setBoolean(index++, c.isWinner());
                    setTimestamp(ps, index++, c.getCreatedAt());
                    setTimestamp(ps, index++, c.getUpdatedAt());
                }
            });
            inserted += applied == null ? 0 : applied;
        }
        return inserted;
    }

    /**
     * Inserts change log entries with stable event ids (idempotent on retry).
     *
     * <p>Deliberately NOT conflict-tolerant: a stable event id collision means the same
     * (dataset version, primary key, content hash) event already exists, which indicates
     * either a genuine duplicate publication or a legacy interrupted run without a
     * recorded offset. Both must surface as an error (rolling back the segment) rather
     * than being silently swallowed. Legitimate retries never reach this point because
     * the resume offset filters already-published candidates before the segment runs.
     */
    public int insertObjectChangeLogs(List<ObjectChangeLog> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO object_change_log ("
                + "id, event_id, source_run_id, object_record_id, object_version,"
                + " change_type, before_json, after_json, source, created_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        int[] results = batch(sql, entries, (ps, entry) -> {
            setUuid(ps, 1, entry.getId());
            setUuid(ps, 2, entry.getEventId());
            setUuid(ps, 3, entry.getSourceRunId());
            setUuid(ps, 4, entry.getObjectRecordId());
            ps.setLong(5, entry.getObjectVersion());
            ps.setString(6, entry.getChangeType());
            setJson(ps, 7, entry.getBeforeJson());
            setJson(ps, 8, entry.getAfterJson());
            ps.setString(9, entry.getSource());
            setTimestamp(ps, 10, entry.getCreatedAt());
        });
        return countApplied(results);
    }

    /** Inserts search outbox events (unique per object_record_id x object_version). */
    public int insertObjectSearchOutboxEvents(List<ObjectSearchOutboxEvent> events) {
        if (events.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO object_search_outbox ("
                + "id, project_id, object_record_id, object_version, operation,"
                + " attempt_count, next_retry_at, processed_at, last_error, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING";
        int[] results = batch(sql, events, (ps, event) -> {
            setUuid(ps, 1, event.getId());
            setUuid(ps, 2, event.getProjectId());
            setUuid(ps, 3, event.getObjectRecordId());
            ps.setLong(4, event.getObjectVersion());
            ps.setString(5, event.getOperation());
            ps.setInt(6, event.getAttemptCount());
            setTimestamp(ps, 7, event.getNextRetryAt());
            setTimestamp(ps, 8, event.getProcessedAt());
            ps.setString(9, event.getLastError());
            setTimestamp(ps, 10, event.getCreatedAt());
            setTimestamp(ps, 11, event.getUpdatedAt());
        });
        return countApplied(results);
    }

    // ---------- materialization fast path (WHONTO-113 follow-up) ----------

    /**
     * Batch-inserts funnel candidates. Duplicate primary keys inside one run are
     * rejected by the database unique constraint (uk_funnel_candidate_identity);
     * the caller maps the failure to FUNNEL_DUPLICATE_PRIMARY_KEY with a row number.
     */
    public void insertFunnelCandidates(
            List<com.mgdaas.whartonto.runtime.model.FunnelCandidate> candidates
    ) {
        if (candidates.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO funnel_run_object_candidate ("
                + "id, funnel_run_id, primary_key, properties_json, content_hash,"
                + " operation, source_row_number, created_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        for (List<com.mgdaas.whartonto.runtime.model.FunnelCandidate> slice : partition(candidates)) {
            jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, candidate) -> {
                setUuid(ps, 1, candidate.getId());
                setUuid(ps, 2, candidate.getFunnelRunId());
                ps.setString(3, candidate.getPrimaryKey());
                setJson(ps, 4, candidate.getPropertiesJson());
                ps.setString(5, candidate.getContentHash());
                ps.setString(6, candidate.getOperation());
                ps.setLong(7, candidate.getSourceRowNumber());
                setTimestamp(ps, 8, candidate.getCreatedAt());
            });
        }
    }

    /** Batch-inserts funnel link candidates (no unique constraint; plain batch). */
    public void insertFunnelLinkCandidates(
            List<com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate> candidates
    ) {
        if (candidates.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO funnel_run_link_candidate ("
                + "id, funnel_run_id, link_mapping_id, source_primary_key,"
                + " target_primary_key, source_row_number, created_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?)";
        for (List<com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate> slice : partition(candidates)) {
            jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, candidate) -> {
                setUuid(ps, 1, candidate.getId());
                setUuid(ps, 2, candidate.getFunnelRunId());
                setUuid(ps, 3, candidate.getLinkMappingId());
                ps.setString(4, candidate.getSourcePrimaryKey());
                ps.setString(5, candidate.getTargetPrimaryKey());
                ps.setLong(6, candidate.getSourceRowNumber());
                setTimestamp(ps, 7, candidate.getCreatedAt());
            });
        }
    }

    // ---------- link fast path (WHONTO-113) ----------

    /** Inserts object links, skipping identities that already exist; returns inserted count. */
    public int insertObjectLinks(List<com.mgdaas.whartonto.runtime.model.ObjectLink> links) {
        if (links.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO object_link ("
                + "id, project_id, link_type_id, source_object_id, target_object_id,"
                + " link_mapping_id, source_version, created_at, updated_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING";
        int[] results = batch(sql, links, (ps, link) -> {
            setUuid(ps, 1, link.getId());
            setUuid(ps, 2, link.getProjectId());
            setUuid(ps, 3, link.getLinkTypeId());
            setUuid(ps, 4, link.getSourceObjectId());
            setUuid(ps, 5, link.getTargetObjectId());
            setUuid(ps, 6, link.getLinkMappingId());
            setUuid(ps, 7, link.getSourceVersion());
            setTimestamp(ps, 8, link.getCreatedAt());
            setTimestamp(ps, 9, link.getUpdatedAt());
        });
        return countApplied(results);
    }

    /** Upserts link source states (one per unique link identity). */
    public void upsertObjectLinkSourceStates(
            List<com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState> states
    ) {
        if (states.isEmpty()) {
            return;
        }
        // H2 (test) does not accept ON CONFLICT ... DO UPDATE with EXCLUDED; route by
        // database product exactly like upsertObjectSourceStates.
        boolean postgres = isPostgres();
        String sql = postgres ? PG_UPSERT_LINK_SOURCE_STATE : H2_UPSERT_LINK_SOURCE_STATE;
        for (List<com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState> slice : partition(states)) {
            if (postgres) {
                jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, state) -> fillLinkSourceState(ps, state));
            } else {
                for (com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState state : slice) {
                    jdbcTemplate.update(con -> {
                        PreparedStatement ps = con.prepareStatement(sql);
                        fillLinkSourceState(ps, state);
                        return ps;
                    });
                }
            }
        }
    }

    private static final String PG_UPSERT_LINK_SOURCE_STATE =
            "INSERT INTO object_link_source_state ("
                    + "id, project_id, object_link_id, link_mapping_id, source_primary_key,"
                    + " target_primary_key, source_version, source_run_id, last_seen_at, created_at, updated_at"
                    + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                    + " ON CONFLICT (object_link_id, link_mapping_id) DO UPDATE SET"
                    + " source_primary_key = EXCLUDED.source_primary_key,"
                    + " target_primary_key = EXCLUDED.target_primary_key,"
                    + " source_version = EXCLUDED.source_version,"
                    + " source_run_id = EXCLUDED.source_run_id,"
                    + " last_seen_at = EXCLUDED.last_seen_at,"
                    + " updated_at = EXCLUDED.updated_at";

    private static final String H2_UPSERT_LINK_SOURCE_STATE =
            "MERGE INTO object_link_source_state AS target"
                    + " USING (VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)) AS source ("
                    + " id, project_id, object_link_id, link_mapping_id, source_primary_key,"
                    + " target_primary_key, source_version, source_run_id, last_seen_at, created_at, updated_at"
                    + ")"
                    + " ON target.object_link_id = source.object_link_id"
                    + " AND target.link_mapping_id = source.link_mapping_id"
                    + " WHEN MATCHED THEN UPDATE SET"
                    + " source_primary_key = source.source_primary_key,"
                    + " target_primary_key = source.target_primary_key,"
                    + " source_version = source.source_version,"
                    + " source_run_id = source.source_run_id,"
                    + " last_seen_at = source.last_seen_at,"
                    + " updated_at = source.updated_at"
                    + " WHEN NOT MATCHED THEN INSERT ("
                    + " id, project_id, object_link_id, link_mapping_id, source_primary_key,"
                    + " target_primary_key, source_version, source_run_id, last_seen_at, created_at, updated_at"
                    + ") VALUES ("
                    + " source.id, source.project_id, source.object_link_id, source.link_mapping_id,"
                    + " source.source_primary_key, source.target_primary_key, source.source_version,"
                    + " source.source_run_id, source.last_seen_at, source.created_at, source.updated_at"
                    + ")";

    private static void fillLinkSourceState(
            PreparedStatement ps,
            com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState state
    ) throws SQLException {
        setUuid(ps, 1, state.getId());
        setUuid(ps, 2, state.getProjectId());
        setUuid(ps, 3, state.getObjectLinkId());
        setUuid(ps, 4, state.getLinkMappingId());
        ps.setString(5, state.getSourcePrimaryKey());
        ps.setString(6, state.getTargetPrimaryKey());
        setUuid(ps, 7, state.getSourceVersion());
        setUuid(ps, 8, state.getSourceRunId());
        setTimestamp(ps, 9, state.getLastSeenAt());
        setTimestamp(ps, 10, state.getCreatedAt());
        setTimestamp(ps, 11, state.getUpdatedAt());
    }

    /** Inserts link change log entries (stable event ids keep retries idempotent). */
    public int insertObjectLinkChangeLogs(
            List<com.mgdaas.whartonto.runtime.model.ObjectLinkChangeLog> entries
    ) {
        if (entries.isEmpty()) {
            return 0;
        }
        String sql = "INSERT INTO object_link_change_log ("
                + "id, event_id, source_run_id, object_link_id, link_type_id,"
                + " source_object_id, target_object_id, change_type, created_at"
                + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING";
        int[] results = batch(sql, entries, (ps, entry) -> {
            setUuid(ps, 1, entry.getId());
            setUuid(ps, 2, entry.getEventId());
            setUuid(ps, 3, entry.getSourceRunId());
            setUuid(ps, 4, entry.getObjectLinkId());
            setUuid(ps, 5, entry.getLinkTypeId());
            setUuid(ps, 6, entry.getSourceObjectId());
            setUuid(ps, 7, entry.getTargetObjectId());
            ps.setString(8, entry.getChangeType());
            setTimestamp(ps, 9, entry.getCreatedAt());
        });
        return countApplied(results);
    }

    /** Upserts unresolved link rows for endpoints that are not hydrated yet. */
    public void upsertUnresolvedObjectLinks(
            List<com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink> unresolved
    ) {
        if (unresolved.isEmpty()) {
            return;
        }
        for (com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink link : unresolved) {
            runtimeMapper.upsertUnresolvedObjectLink(link);
        }
    }

    /** Refreshes provenance for link identities that already existed. */
    public void refreshObjectLinkObservations(
            List<com.mgdaas.whartonto.runtime.model.ObjectLink> links
    ) {
        if (links.isEmpty()) {
            return;
        }
        String sql = "UPDATE object_link SET link_mapping_id = ?, source_version = ?, updated_at = ?"
                + " WHERE project_id = ? AND link_type_id = ?"
                + " AND source_object_id = ? AND target_object_id = ?";
        for (List<com.mgdaas.whartonto.runtime.model.ObjectLink> slice : partition(links)) {
            jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, link) -> {
                setUuid(ps, 1, link.getLinkMappingId());
                setUuid(ps, 2, link.getSourceVersion());
                setTimestamp(ps, 3, link.getUpdatedAt());
                setUuid(ps, 4, link.getProjectId());
                setUuid(ps, 5, link.getLinkTypeId());
                setUuid(ps, 6, link.getSourceObjectId());
                setUuid(ps, 7, link.getTargetObjectId());
            });
        }
    }

    /**
     * Returns the stored link rows ("sourceId:targetId" -> row) that already exist for
     * the link type, so callers can split new inserts (audit + state) from refreshes
     * and address states at the real stored row id instead of a phantom shell id
     * (WHONTO-114: a shell id violates the object_link FK on PostgreSQL). The stable
     * change-log event id includes the run id, so a retry run must NOT write a second
     * CREATED entry for an existing identity.
     */
    public java.util.Map<String, com.mgdaas.whartonto.runtime.model.ObjectLink> findExistingLinks(
            UUID projectId,
            UUID linkTypeId,
            List<String[]> identities
    ) {
        java.util.Map<String, com.mgdaas.whartonto.runtime.model.ObjectLink> existing = new java.util.HashMap<>();
        if (identities.isEmpty()) {
            return existing;
        }
        for (List<String[]> slice : partition(identities)) {
            jdbcTemplate.query(con -> {
                StringBuilder sql = new StringBuilder(
                        "SELECT id, project_id, link_type_id, source_object_id, target_object_id,"
                                + " link_mapping_id, source_version, created_at, updated_at FROM object_link"
                                + " WHERE project_id = ? AND link_type_id = ? AND (source_object_id, target_object_id) IN ("
                );
                for (int i = 0; i < slice.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    sql.append("(?, ?)");
                }
                sql.append(")");
                PreparedStatement ps = con.prepareStatement(sql.toString());
                setUuid(ps, 1, projectId);
                setUuid(ps, 2, linkTypeId);
                int index = 3;
                for (String[] identity : slice) {
                    ps.setObject(index++, UUID.fromString(identity[0]));
                    ps.setObject(index++, UUID.fromString(identity[1]));
                }
                return ps;
            }, rs -> {
                com.mgdaas.whartonto.runtime.model.ObjectLink link =
                        new com.mgdaas.whartonto.runtime.model.ObjectLink();
                link.setId(UUID.fromString(rs.getString(1)));
                link.setProjectId(UUID.fromString(rs.getString(2)));
                link.setLinkTypeId(UUID.fromString(rs.getString(3)));
                link.setSourceObjectId(UUID.fromString(rs.getString(4)));
                link.setTargetObjectId(UUID.fromString(rs.getString(5)));
                String linkMappingId = rs.getString(6);
                link.setLinkMappingId(linkMappingId == null ? null : UUID.fromString(linkMappingId));
                String sourceVersion = rs.getString(7);
                link.setSourceVersion(sourceVersion == null ? null : UUID.fromString(sourceVersion));
                link.setCreatedAt(rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toLocalDateTime());
                link.setUpdatedAt(rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toLocalDateTime());
                existing.put(link.getSourceObjectId() + ":" + link.getTargetObjectId(), link);
            });
        }
        return existing;
    }

    // ---------- helpers ----------

    @FunctionalInterface
    private interface RowSetter<T> {
        void set(PreparedStatement ps, T row) throws SQLException;
    }

    private <T> int[] batch(String sql, List<T> rows, RowSetter<T> setter) {
        int applied = 0;
        for (List<T> slice : partition(rows)) {
            final RowSetter<T> s = setter;
            int[][] parts = jdbcTemplate.batchUpdate(sql, slice, slice.size(), (ps, row) -> {
                s.set(ps, row);
            });
            for (int[] part : parts) {
                for (int result : part) {
                    if (result != Statement.EXECUTE_FAILED) {
                        applied++;
                    }
                }
            }
        }
        return new int[]{applied};
    }

    private <T> List<List<T>> partition(List<T> rows) {
        List<List<T>> slices = new ArrayList<>();
        for (int start = 0; start < rows.size(); start += subBatchSize) {
            slices.add(rows.subList(start, Math.min(start + subBatchSize, rows.size())));
        }
        return slices;
    }

    private static int countApplied(int[] results) {
        int count = 0;
        for (int result : results) {
            if (result != Statement.EXECUTE_FAILED) {
                count++;
            }
        }
        return count;
    }

    private static void setUuid(PreparedStatement ps, int index, UUID value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.OTHER);
        } else {
            ps.setObject(index, value);
        }
    }

    /**
     * Binds a JSON column value. PostgreSQL jsonb columns reject varchar binds
     * ("column is of type jsonb but expression is of type character varying"), so the
     * value goes through {@code setObject(.., Types.OTHER)}; H2 accepts plain strings.
     */
    private static void setJson(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.OTHER);
        } else {
            try {
                ps.setObject(index, value, Types.OTHER);
            } catch (SQLException | AbstractMethodError runtimeIncompatible) {
                ps.setString(index, value);
            }
        }
    }

    private static void setTimestamp(PreparedStatement ps, int index, LocalDateTime value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP);
        } else {
            ps.setTimestamp(index, Timestamp.valueOf(value));
        }
    }
}
