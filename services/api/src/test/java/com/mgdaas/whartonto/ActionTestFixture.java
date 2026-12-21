package com.mgdaas.whartonto;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * Shared M4 fixtures: creates the source → snapshot → dataset → dataset_version →
 * ontology_version chain so object_record rows satisfy every NOT NULL / FK column.
 */
final class ActionTestFixture {

    private ActionTestFixture() {
    }

    /**
     * Creates an isolated project for action tests so shared seeded projects (used by
     * FunnelRun / MappingHydration suites) are never disturbed.
     */
    static String createIsolatedProject(JdbcTemplate jdbc) {
        String projectId = UUID.randomUUID().toString();
        String adminId = "00000000-0000-0000-0000-000000000001";
        String analystId = "00000000-0000-0000-0000-000000000002";
        jdbc.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, 'M4 动作测试项目', 'action 集成测试隔离项目', 'ACTIVE', ?)
                """, projectId, "m4-" + projectId.substring(0, 8), adminId);
        jdbc.update("""
                INSERT INTO project_member (id, project_id, user_id, role)
                VALUES (?, ?, ?, 'PROJECT_ADMIN'), (?, ?, ?, 'ANALYST')
                """, UUID.randomUUID(), projectId, adminId, UUID.randomUUID(), projectId, analystId);
        return projectId;
    }

    static void dropIsolatedProject(JdbcTemplate jdbc, String projectId) {
        clean(jdbc, projectId);
        jdbc.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM project WHERE id = ?", projectId);
    }

    static void clean(JdbcTemplate jdbc, String projectId) {
        jdbc.update("DELETE FROM action_side_effect WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_run_object_result WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_property_edit WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_run WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_type WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_version WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM dataset_version WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_field WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_dataset WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_schema_snapshot WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_source WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
    }

    static UUID insertObjectType(JdbcTemplate jdbc, String projectId, String adminId, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                """, id, projectId, code, code, adminId);
        return id;
    }

    static UUID insertProperty(JdbcTemplate jdbc, String projectId, String adminId,
                               UUID objectTypeId, String code, String dataType) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, projectId, objectTypeId, code, code, dataType);
        return id;
    }

    /** Creates the full lineage chain and one object_record bound to it. */
    static UUID insertObject(JdbcTemplate jdbc, String projectId, String adminId,
                             UUID objectTypeId, String primaryKey, String effectiveJson) {
        UUID sourceId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, external_ref_json, status, created_by)
                VALUES (?, ?, 'Action fixture', ?, 'POSTGRES', '{}', '{}', 'ACTIVE', ?)
                """, sourceId, projectId, "src-" + sourceId.toString().substring(0, 8), adminId);
        UUID snapshotId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', ?)
                """, snapshotId, projectId, sourceId, adminId);
        UUID datasetId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO data_dataset (
                    id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                    external_name, sync_mode, locator_json
                ) VALUES (?, ?, ?, ?, ?, ?, 'TABLE', ?, 'FULL_REFRESH',
                    '{"schema":"staging","table":"objects"}' FORMAT JSON)
                """, datasetId, projectId, sourceId, snapshotId,
                "ds-" + datasetId.toString().substring(0, 8), "ds", "staging.objects");
        UUID datasetVersionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO dataset_version (
                    id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                    data_locator_json, created_by
                ) VALUES (?, ?, ?, 1, ?, 'COMMITTED', 1,
                    '{"schema":"staging","table":"objects"}' FORMAT JSON, ?)
                """, datasetVersionId, projectId, datasetId, snapshotId, adminId);
        Long maxVersionNo = jdbc.queryForObject(
                "SELECT COALESCE(MAX(version_no), 0) FROM ontology_version WHERE project_id = ?",
                Long.class, projectId);
        UUID ontologyVersionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, ?, '{}', ?)
                """, ontologyVersionId, projectId, maxVersionNo + 1, adminId);

        UUID objectId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, source_version,
                    primary_key, base_properties, effective_properties, content_hash, object_version,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, now(), now())
                """, objectId, projectId, objectTypeId, ontologyVersionId, datasetVersionId,
                primaryKey, effectiveJson, effectiveJson, "hash-" + primaryKey);
        return objectId;
    }

    /**
     * Creates an FK-style link chain: link type (source -> target) plus an INCOMING
     * link mapping that binds the target-side FK property code to the referenced
     * type's identity property, backed by a data_field on the FK holder's dataset.
     * Returns {linkTypeId, linkMappingId}.
     */
    static UUID[] insertFkLink(JdbcTemplate jdbc, String projectId, String adminId,
                               UUID sourceTypeId, UUID targetTypeId, String fkPropertyCode) {
        UUID linkTypeId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_link_type (id, project_id, code, name, source_object_type_id,
                    target_object_type_id, cardinality)
                VALUES (?, ?, ?, ?, ?, ?, 'ONE_TO_MANY')
                """, linkTypeId, projectId, "lt-" + linkTypeId.toString().substring(0, 8),
                "lt", sourceTypeId, targetTypeId);
        // FK field lives on the FK holder's dataset — reuse the holder's own dataset chain
        // by looking up the dataset from any object of the target type created by this fixture
        UUID datasetId = jdbc.queryForObject(
                "SELECT ds.id FROM data_dataset ds JOIN dataset_version dv ON dv.dataset_id = ds.id " +
                        "JOIN object_record o ON o.source_version = dv.id WHERE ds.project_id = ? " +
                        "AND o.object_type_id = ? LIMIT 1", UUID.class, projectId, targetTypeId);
        UUID snapshotId = jdbc.queryForObject(
                "SELECT schema_snapshot_id FROM data_dataset WHERE id = ?", UUID.class, datasetId);
        UUID fieldId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO data_field (id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal)
                VALUES (?, ?, ?, ?, ?, ?, 'STRING', true, 1)
                """, fieldId, projectId, datasetId, snapshotId, fkPropertyCode, fkPropertyCode);
        UUID referencedIdentityPropertyId = jdbc.queryForObject(
                "SELECT p.id FROM ontology_property p WHERE p.project_id = ? AND p.object_type_id = ? " +
                        "ORDER BY p.sort_order ASC, p.created_at ASC LIMIT 1", UUID.class, projectId, sourceTypeId);
        UUID mappingId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_mapping (id, project_id, dataset_id, object_type_id, name, status, schema_snapshot_id)
                VALUES (?, ?, ?, ?, 'fk fixture mapping', 'ACTIVE', ?)
                """, mappingId, projectId, datasetId, targetTypeId, snapshotId);
        UUID linkMappingId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_link_mapping (id, project_id, mapping_id, link_type_id, source_field_id,
                    direction, referenced_object_type_id, referenced_identity_property_id, orphan_policy)
                VALUES (?, ?, ?, ?, ?, 'INCOMING', ?, ?, 'DEFER')
                """, linkMappingId, projectId, mappingId, linkTypeId, fieldId,
                sourceTypeId, referencedIdentityPropertyId);
        return new UUID[]{linkTypeId, linkMappingId};
    }
}
