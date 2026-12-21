package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.runtime.service.ObjectPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Segment-level semantics of the publication pipeline (WHONTO-113): with
 * {@code publish-segment-size=1} every candidate is its own transaction, so a
 * mid-publication failure leaves all earlier segments durably committed and a
 * retry resumes from the dataset-version offset instead of replaying them.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "whartonto.runtime.funnel.publish-segment-size=1")
class ObjectPublisherSegmentationTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID VERSION_ID = UUID.fromString("86000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString("86000000-0000-0000-0000-000000000002");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("86000000-0000-0000-0000-000000000003");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("86000000-0000-0000-0000-000000000004");
    private static final UUID MAPPING_ID = UUID.fromString("86000000-0000-0000-0000-000000000005");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectPublisher publisher;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_link_change_log");
        jdbcTemplate.update("DELETE FROM unresolved_object_link");
        jdbcTemplate.update("DELETE FROM object_search_outbox");
        jdbcTemplate.update("DELETE FROM object_link");
        jdbcTemplate.update("DELETE FROM object_property_contribution");
        jdbcTemplate.update("DELETE FROM object_source_state");
        jdbcTemplate.update("DELETE FROM object_record");
        jdbcTemplate.update("DELETE FROM funnel_run_link_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run_object_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run");
        jdbcTemplate.update("DELETE FROM dataset_version");
        jdbcTemplate.update("DELETE FROM ontology_mapping WHERE id = ?", MAPPING_ID);
        insertRun();
    }

    @Test
    void retryResumesFromPublishedOffsetWithoutDuplicatingCommittedSegments() {
        // Row 1 publishes fine (its own segment/transaction); row 2 collides on a
        // pre-existing stable event id and fails — a mid-publication crash after one
        // committed segment.
        String firstHash = sha256("{\"name\":\"First\"}");
        String blockedHash = repeated('z');
        insertCandidate("first", "{\"name\":\"First\"}", firstHash, 1);
        insertCandidate("blocked", "{\"name\":\"Blocked\"}", blockedHash, 2);
        jdbcTemplate.update("""
                INSERT INTO object_change_log (
                    id, event_id, source_run_id, object_record_id, object_version,
                    change_type, before_json, after_json, source, created_at
                ) VALUES (?, ?, RANDOM_UUID(), RANDOM_UUID(), 1, 'CREATED', NULL,
                    '{"seed":true}' FORMAT JSON, 'seed', now())
                """, UUID.randomUUID(), ObjectPublisher.stableEventId(VERSION_ID, "blocked", blockedHash));

        assertThatThrownBy(() -> publisher.publish(RUN_ID)).isInstanceOf(RuntimeException.class);

        // Segment 1 committed atomically: object exists and both offsets advanced.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_record WHERE primary_key = 'first'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT last_published_offset FROM dataset_version WHERE id = ?", Long.class, VERSION_ID
        )).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_record WHERE primary_key = 'blocked'", Integer.class
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID
        )).isEqualTo("RUNNING");

        // Retry: the seed conflict is gone, the same dataset version gets a new attempt.
        jdbcTemplate.update("DELETE FROM object_change_log WHERE source = 'seed'");
        jdbcTemplate.update("""
                UPDATE funnel_run SET status = 'RUNNING', active_slot = 1,
                    error_code = NULL, error_summary = NULL WHERE id = ?
                """, RUN_ID);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        // Only the unpublished row ran.
        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.readCount()).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM object_record", Integer.class))
                .isEqualTo(2);
        // Exactly one FUNNEL event per object — no duplicates from the retry.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_change_log WHERE source = 'FUNNEL'", Integer.class
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT published_offset FROM funnel_run WHERE id = ?", Long.class, RUN_ID
        )).isEqualTo(2L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID
        )).isEqualTo("SUCCEEDED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM dataset_version WHERE id = ?", String.class, VERSION_ID
        )).isEqualTo("CONSUMED");
    }

    @Test
    void progressOffsetsAreVisibleAfterEachCommittedSegment() {
        insertCandidate("solo", "{\"name\":\"Solo\"}", sha256("{\"name\":\"Solo\"}"), 5);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.createdCount()).isEqualTo(1);
        // readCount reflects the candidate total; published offset the last row number.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT published_offset FROM funnel_run WHERE id = ?", Long.class, RUN_ID
        )).isEqualTo(5L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT last_published_offset FROM dataset_version WHERE id = ?", Long.class, VERSION_ID
        )).isEqualTo(5L);
    }

    private void insertRun() {
        jdbcTemplate.update("""
                INSERT INTO dataset_version (
                    id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                    data_locator_json, created_at, updated_at
                ) VALUES (?, ?, RANDOM_UUID(), 1, RANDOM_UUID(), 'HYDRATING', 1,
                    '{"schema":"staging","table":"customers"}' FORMAT JSON, now(), now())
                """, VERSION_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO funnel_run (
                    id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                    status, active_slot, attempt_no, started_at, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 1, 1, now(), now())
                """, RUN_ID, PROJECT_ID, VERSION_ID, MAPPING_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID);
    }

    private void insertCandidate(String primaryKey, String json, String hash, long row) {
        jdbcTemplate.update("""
                INSERT INTO funnel_run_object_candidate (
                    id, funnel_run_id, primary_key, properties_json, content_hash, operation, source_row_number
                ) VALUES (RANDOM_UUID(), ?, ?, ? FORMAT JSON, ?, 'UPSERT', ?)
                """, RUN_ID, primaryKey, json, hash, row);
    }

    private static String repeated(char value) {
        return String.valueOf(value).repeat(64);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
