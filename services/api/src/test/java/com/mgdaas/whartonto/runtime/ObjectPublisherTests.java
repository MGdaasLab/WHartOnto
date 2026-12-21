package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.runtime.service.ObjectPublisher;
import com.mgdaas.whartonto.runtime.service.FunnelJobStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ObjectPublisherTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID VERSION_ID = UUID.fromString("85000000-0000-0000-0000-000000000001");
    private static final UUID RUN_ID = UUID.fromString("85000000-0000-0000-0000-000000000002");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("85000000-0000-0000-0000-000000000003");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("85000000-0000-0000-0000-000000000004");
    private static final UUID MAPPING_ID = UUID.fromString("85000000-0000-0000-0000-000000000005");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectPublisher publisher;

    @Autowired
    private FunnelJobStateService stateService;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM object_marking");
        jdbcTemplate.update("DELETE FROM marking_rule");
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_link_change_log");
        jdbcTemplate.update("DELETE FROM unresolved_object_link");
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
    void atomicallyCreatesUpdatesAndRefreshesUnchangedObjects() {
        String newHash = sha256("{\"name\":\"New\"}");
        insertCandidate("new", "{\"name\":\"New\"}", newHash, 1);
        insertCandidate("updated", "{\"name\":\"After\"}", sha256("{\"name\":\"After\"}"), 2);
        String sameHash = sha256("{\"name\":\"Same\"}");
        insertCandidate("same", "{\"name\":\"Same\"}", sameHash, 3);
        insertObject("updated", "{\"name\":\"Before\"}", hash('d'), 3);
        insertObject("same", "{\"name\":\"Same\"}", sameHash, 7);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.updatedCount()).isEqualTo(1);
        assertThat(result.unchangedCount()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID))
                .isEqualTo("SUCCEEDED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM dataset_version WHERE id = ?", String.class, VERSION_ID))
                .isEqualTo("CONSUMED");
        assertThat(jdbcTemplate.queryForObject("SELECT object_version FROM object_record WHERE primary_key = 'same'", Long.class))
                .isEqualTo(7);
        assertThat(jdbcTemplate.queryForObject("SELECT source_version FROM object_record WHERE primary_key = 'same'", UUID.class))
                .isEqualTo(VERSION_ID);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM object_change_log", Integer.class)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT event_id FROM object_change_log WHERE change_type = 'CREATED'",
                UUID.class
        )).isEqualTo(ObjectPublisher.stableEventId(VERSION_ID, "new", newHash));
    }

    @Test
    void repeatPublicationKeepsLinkProvenanceOnTheStoredLinkRow() {
        UUID sourceId = insertObject("order-1", "{\"name\":\"O1\"}", hash('1'), 1);
        UUID targetId = insertObject("customer-1", "{\"name\":\"C1\"}", hash('2'), 1);
        UUID linkTypeId = UUID.randomUUID();
        UUID linkMappingId = seedLinkMapping(linkTypeId);
        UUID storedLinkId = UUID.randomUUID();
        // Simulate the link already existing from a previous run (e.g. created by the
        // late-link resolver): the stored row carries its own identity.
        jdbcTemplate.update("""
                INSERT INTO object_link (
                    id, project_id, link_type_id, source_object_id, target_object_id,
                    link_mapping_id, source_version, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())
                """, storedLinkId, PROJECT_ID, linkTypeId, sourceId, targetId,
                linkMappingId, VERSION_ID);
        seedLinkCandidate(linkMappingId, "order-1", "customer-1");

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        // The run must succeed and must not report the existing link as created again.
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID))
                .isEqualTo("SUCCEEDED");
        assertThat(result.linkCreatedCount()).isZero();
        // Regression (WHONTO-114): the source-state row for an already-existing link
        // must point at the stored link row, not at a phantom shell id.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_link_source_state state "
                        + "JOIN object_link link ON link.id = state.object_link_id",
                Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_link_source_state", Integer.class
        )).isEqualTo(1);
        // Provenance refresh keeps the run's dataset version observable.
        assertThat(jdbcTemplate.queryForObject(
                "SELECT source_version FROM object_link WHERE id = ?", UUID.class, storedLinkId
        )).isEqualTo(VERSION_ID);
    }

    private UUID seedLinkMapping(UUID linkTypeId) {
        UUID linkMappingId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_link_mapping (
                    id, project_id, mapping_id, link_type_id, source_field_id, direction,
                    referenced_object_type_id, referenced_identity_property_id, orphan_policy, created_at
                ) VALUES (?, ?, ?, ?, RANDOM_UUID(), 'OUTGOING', ?, RANDOM_UUID(), 'DEFER', now())
                """, linkMappingId, PROJECT_ID, MAPPING_ID, linkTypeId, OBJECT_TYPE_ID);
        return linkMappingId;
    }

    private void seedLinkCandidate(UUID linkMappingId, String sourceKey, String targetKey) {
        jdbcTemplate.update("""
                INSERT INTO funnel_run_link_candidate (
                    id, funnel_run_id, link_mapping_id, source_primary_key, target_primary_key, source_row_number
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, 1)
                """, RUN_ID, linkMappingId, sourceKey, targetKey);
    }

    @Test
    void publicationFailureRollsBackObjectsAndTerminalStates() {
        String hash = hash('z');
        insertCandidate("blocked", "{\"name\":\"Blocked\"}", hash, 1);
        UUID collidingEvent = ObjectPublisher.stableEventId(VERSION_ID, "blocked", hash);
        jdbcTemplate.update("""
                INSERT INTO object_change_log (
                    id, event_id, source_run_id, object_record_id, object_version,
                    change_type, before_json, after_json, source, created_at
                ) VALUES (?, ?, RANDOM_UUID(), RANDOM_UUID(), 1, 'CREATED', NULL,
                    '{"seed":true}' FORMAT JSON, 'seed', now())
                """, UUID.randomUUID(), collidingEvent);

        assertThatThrownBy(() -> publisher.publish(RUN_ID)).isInstanceOf(RuntimeException.class);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM object_record WHERE primary_key = 'blocked'", Integer.class))
                .isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID))
                .isEqualTo("RUNNING");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM dataset_version WHERE id = ?", String.class, VERSION_ID))
                .isEqualTo("HYDRATING");
    }

    @Test
    void deltaTombstoneRemovesOnlyTheMappingContributionAndSoftDeletesUnownedObject() {
        jdbcTemplate.update("UPDATE dataset_version SET batch_mode = 'UPSERT_DELTA' WHERE id = ?", VERSION_ID);
        insertCandidate("removed", "{}", hash('0'), 1, "DELETE");
        UUID objectId = insertObject("removed", "{\"name\":\"Before\"}", hash('d'), 3);
        jdbcTemplate.update("""
                INSERT INTO object_source_state (
                    id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,
                    source_version, source_run_id, source_priority, conflict_policy, last_seen_at
                ) VALUES (RANDOM_UUID(), ?, ?, ?, 'removed', '{"name":"Before"}' FORMAT JSON,
                    ?, ?, 0, 'PRIORITY', now())
                """, PROJECT_ID, objectId, MAPPING_ID, VERSION_ID, RUN_ID);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.deletedCount()).isEqualTo(1);
        assertThat(result.updatedCount()).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_count FROM funnel_run WHERE id = ?", Long.class, RUN_ID
        )).isEqualTo(1L);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_source_state WHERE object_record_id = ?", Integer.class, objectId
        )).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM object_record WHERE id = ?", Boolean.class, objectId
        )).isTrue();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM object_change_log WHERE object_record_id = ? AND change_type = 'DELETED'",
                Integer.class,
                objectId
        )).isEqualTo(1);
    }

    @Test
    void fullSnapshotDeletesMissingContributionsWhenTheMappingPolicyRequiresIt() {
        insertMapping("DELETE_CONTRIBUTION");
        UUID objectId = insertObject("missing", "{\"name\":\"Before\"}", hash('d'), 3);
        jdbcTemplate.update("""
                INSERT INTO object_source_state (
                    id, project_id, object_record_id, mapping_id, source_primary_key, properties_json,
                    source_version, source_run_id, source_priority, conflict_policy, last_seen_at
                ) VALUES (RANDOM_UUID(), ?, ?, ?, 'missing', '{"name":"Before"}' FORMAT JSON,
                    ?, ?, 0, 'PRIORITY', now())
                """, PROJECT_ID, objectId, MAPPING_ID, VERSION_ID, RUN_ID);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.deletedCount()).isEqualTo(1);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM object_record WHERE id = ?", Boolean.class, objectId
        )).isTrue();
    }

    @Test
    void staleRecoveryFailsRunAndReturnsVersionToCommitted() {
        jdbcTemplate.update(
                "UPDATE funnel_run SET heartbeat_at = ?, started_at = ? WHERE id = ?",
                LocalDateTime.now().minusHours(2),
                LocalDateTime.now().minusHours(2),
                RUN_ID
        );

        stateService.recoverStale(LocalDateTime.now().minusMinutes(30));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM funnel_run WHERE id = ?", String.class, RUN_ID))
                .isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject("SELECT error_code FROM funnel_run WHERE id = ?", String.class, RUN_ID))
                .isEqualTo("FUNNEL_RUN_STALE");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM dataset_version WHERE id = ?", String.class, VERSION_ID))
                .isEqualTo("COMMITTED");
    }

    @Test
    void onlyOneWorkerCanClaimAPendingRun() {
        jdbcTemplate.update("UPDATE funnel_run SET status = 'PENDING', started_at = NULL WHERE id = ?", RUN_ID);

        assertThat(stateService.claim(RUN_ID)).isPresent();
        assertThat(stateService.claim(RUN_ID)).isEmpty();
    }

    /* ===== WHONTO-38 Task 8: hydrate 规则评估（publishSegment 段事务内） ===== */

    /** T1: 段发布 created/updated 行命中 enabled 规则 → object_marking 以 source=RULE 写入并带规则 id。 */
    @Test
    void publishEvaluatesMarkingRulesForCreatedAndUpdatedRows() {
        UUID markingId = insertSecurityMarking("CONFIDENTIAL");
        UUID ruleId = insertMarkingRule("level_gold_marks_confidential", markingId,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"GOLD\"}");
        // created row: fast path (brand-new object)
        insertCandidate("gold-new", "{\"level\":\"GOLD\"}", sha256("{\"level\":\"GOLD\"}"), 1);
        // updated row: slow path (existing object, properties change)
        insertCandidate("gold-upd", "{\"level\":\"GOLD\"}", sha256("{\"level\":\"GOLD\"}"), 2);
        insertObject("gold-upd", "{\"level\":\"BASIC\"}", hash('d'), 3);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.createdCount()).isEqualTo(1);
        assertThat(result.updatedCount()).isEqualTo(1);
        for (String primaryKey : List.of("gold-new", "gold-upd")) {
            Map<String, Object> marking = jdbcTemplate.queryForMap(
                    "SELECT om.source, om.marking_rule_id FROM object_marking om "
                            + "JOIN object_record r ON r.id = om.object_record_id "
                            + "WHERE r.primary_key = ?",
                    primaryKey);
            assertThat(marking.get("source")).isEqualTo("RULE");
            assertThat(marking.get("marking_rule_id")).isEqualTo(ruleId);
        }
    }

    /** T2: 行变更后不再命中规则 → 既有标记保留（禁用/未命中不撤标）。 */
    @Test
    void publishKeepsExistingMarkingWhenRowNoLongerMatchesTheRule() {
        UUID markingId = insertSecurityMarking("CONFIDENTIAL");
        UUID ruleId = insertMarkingRule("level_gold_marks_confidential", markingId,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"GOLD\"}");
        // existing object already carries a rule marking from an earlier publish
        UUID objectId = insertObject("faded", "{\"level\":\"GOLD\"}", hash('d'), 3);
        jdbcTemplate.update("""
                INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source, marking_rule_id)
                VALUES (RANDOM_UUID(), ?, ?, ?, 'RULE', ?)
                """, PROJECT_ID, objectId, markingId, ruleId);
        // the new candidate drops the row out of the rule's condition
        insertCandidate("faded", "{\"level\":\"BASIC\"}", sha256("{\"level\":\"BASIC\"}"), 1);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.updatedCount()).isEqualTo(1);
        Map<String, Object> marking = jdbcTemplate.queryForMap(
                "SELECT source, marking_rule_id FROM object_marking WHERE object_record_id = ?", objectId);
        assertThat(marking.get("source")).isEqualTo("RULE");
        assertThat(marking.get("marking_rule_id")).isEqualTo(ruleId);
    }

    /** T3: 同 (object, marking) 已有 MANUAL 标记 → 规则 UPSERT 不覆盖（source 保持 MANUAL）。 */
    @Test
    void publishDoesNotOverwriteManualMarkingWhenRuleHits() {
        UUID markingId = insertSecurityMarking("CONFIDENTIAL");
        insertMarkingRule("level_gold_marks_confidential", markingId,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"GOLD\"}");
        UUID objectId = insertObject("manual-keep", "{\"level\":\"GOLD\"}", hash('d'), 3);
        UUID manualRowId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source)
                VALUES (?, ?, ?, ?, 'MANUAL')
                """, manualRowId, PROJECT_ID, objectId, markingId);
        // re-publish the same shape so the rule still hits the row
        insertCandidate("manual-keep", "{\"level\":\"GOLD\"}", sha256("{\"level\":\"GOLD\"}"), 1);

        ObjectPublisher.PublicationResult result = publisher.publish(RUN_ID);

        assertThat(result.updatedCount()).isEqualTo(1);
        Map<String, Object> marking = jdbcTemplate.queryForMap(
                "SELECT id, source, marking_rule_id FROM object_marking WHERE object_record_id = ?", objectId);
        assertThat(marking.get("id")).isEqualTo(manualRowId);
        assertThat(marking.get("source")).isEqualTo("MANUAL");
        assertThat(marking.get("marking_rule_id")).isNull();
    }

    private UUID insertSecurityMarking(String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO security_marking (id, project_id, code, name)
                VALUES (?, ?, ?, ?)
                """, id, PROJECT_ID, code, code);
        return id;
    }

    private UUID insertMarkingRule(String name, UUID markingId, String conditionJson) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO marking_rule (id, project_id, name, object_type_id, marking_id, condition_json, enabled)
                VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, TRUE)
                """, id, PROJECT_ID, name, OBJECT_TYPE_ID, markingId, conditionJson);
        return id;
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

    private void insertMapping(String missingRowPolicy) {
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping (
                    id, project_id, dataset_id, object_type_id, name, status,
                    missing_row_policy, source_priority, conflict_policy, created_at, updated_at
                ) VALUES (?, ?, RANDOM_UUID(), ?, 'M3 source', 'ACTIVE', ?, 0, 'PRIORITY', now(), now())
                """, MAPPING_ID, PROJECT_ID, OBJECT_TYPE_ID, missingRowPolicy);
    }

    private void insertCandidate(String primaryKey, String json, String hash, long row) {
        insertCandidate(primaryKey, json, hash, row, "UPSERT");
    }

    private void insertCandidate(String primaryKey, String json, String hash, long row, String operation) {
        jdbcTemplate.update("""
                INSERT INTO funnel_run_object_candidate (
                    id, funnel_run_id, primary_key, properties_json, content_hash, operation, source_row_number
                ) VALUES (RANDOM_UUID(), ?, ?, ? FORMAT JSON, ?, ?, ?)
                """, RUN_ID, primaryKey, json, hash, operation, row);
    }

    private UUID insertObject(String primaryKey, String json, String hash, long version) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, ?, RANDOM_UUID())
                """, id, PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, primaryKey, json, json, hash, version);
        return id;
    }

    private String hash(char value) {
        return String.valueOf(value).repeat(64);
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
