package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.runtime.service.ObjectPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Throughput guard for the publication fast path (WHONTO-113): 20k brand-new objects
 * with a handful of properties each must publish well inside the seconds range on the
 * H2 test datasource. Before the batch fast path the same workload meant ~200k+
 * mapper round trips; this test fails loudly if the fast path ever regresses to
 * row-by-row writes.
 */
@SpringBootTest
@ActiveProfiles("test")
class ObjectPublisherThroughputTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID VERSION_ID = UUID.fromString("87000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString("87000000-0000-0000-0000-000000000002");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("87000000-0000-0000-0000-000000000003");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("87000000-0000-0000-0000-000000000004");
    private static final UUID MAPPING_ID = UUID.fromString("87000000-0000-0000-0000-000000000005");
    private static final int ROWS = 20_000;
    private static final long BUDGET_MILLIS = 120_000;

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
    void publishesTwentyThousandNewObjectsWithinBudget() {
        // Batch-insert candidates directly (this test exercises publication, not
        // materialization).
        List<Integer> indexes = new java.util.ArrayList<>(ROWS);
        for (int i = 1; i <= ROWS; i++) {
            indexes.add(i);
        }
        jdbcTemplate.batchUpdate(
                "INSERT INTO funnel_run_object_candidate ("
                        + "id, funnel_run_id, primary_key, properties_json, content_hash, operation, source_row_number"
                        + ") VALUES (RANDOM_UUID(), ?, ?, ? FORMAT JSON, ?, 'UPSERT', ?)",
                indexes,
                indexes.size(),
                (ps, index) -> {
                    String key = "bulk-" + index;
                    String json = "{\"name\":\"N" + index + "\",\"qty\":" + index + ",\"price\":" + (index * 3) + "}";
                    ps.setObject(1, RUN_ID);
                    ps.setString(2, key);
                    ps.setString(3, json);
                    ps.setString(4, UUID.nameUUIDFromBytes(json.getBytes()).toString().replace("-", "").repeat(2).substring(0, 64));
                    ps.setLong(5, index);
                }
        );

        long started = System.currentTimeMillis();
        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);
        long elapsed = System.currentTimeMillis() - started;

        assertThat(result.createdCount()).isEqualTo(ROWS);
        assertThat(result.readCount()).isEqualTo(ROWS);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_property_contribution", Integer.class
        )).isEqualTo(ROWS * 3);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_change_log WHERE source = 'FUNNEL'", Integer.class
        )).isEqualTo(ROWS);
        // Winners precomputed on the fast path: every contribution is a winner.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_property_contribution WHERE winner", Integer.class
        )).isEqualTo(ROWS * 3);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID
        )).isEqualTo("SUCCEEDED");

        // Guard: the whole publication must fit comfortably inside the budget; a
        // regression to per-row mapper writes blows past it by an order of magnitude.
        assertThat(elapsed).as("publication of %d rows took %dms (budget %dms)", ROWS, elapsed, BUDGET_MILLIS)
                .isLessThan(BUDGET_MILLIS);
    }

    private void insertRun() {
        jdbcTemplate.update("""
                INSERT INTO dataset_version (
                    id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                    data_locator_json, created_at, updated_at
                ) VALUES (?, ?, RANDOM_UUID(), 1, RANDOM_UUID(), 'HYDRATING', 1,
                    '{"schema":"staging","table":"bulk"}' FORMAT JSON, now(), now())
                """, VERSION_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO funnel_run (
                    id, project_id, dataset_version_id, mapping_id, object_type_id, ontology_version_id,
                    status, active_slot, attempt_no, started_at, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 1, 1, now(), now())
                """, RUN_ID, PROJECT_ID, VERSION_ID, MAPPING_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID);
    }
}
