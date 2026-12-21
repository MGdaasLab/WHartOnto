package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class FlywayMigrationContractTests {
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void appliedMigrationsKeepStableChecksums() throws Exception {
        Map<String, Integer> appliedChecksums = Map.of(
                "db/migration/V1__create_control_plane_schema.sql", -1552140018,
                "db/migration/V2__seed_foundation_data.sql", 1670298890
        );

        for (Map.Entry<String, Integer> entry : appliedChecksums.entrySet()) {
            assertThat(flywayChecksum(entry.getKey())).isEqualTo(entry.getValue());
        }
    }

    @Test
    void gitLikeWorkflowMigrationCreatesBranchCommitAndProposalColumns() throws Exception {
        String migration = migrationText("db/migration/V4__add_ontology_branch_commit_workflow.sql");

        assertThat(migration).contains("CREATE TABLE ontology_branch");
        assertThat(migration).contains("CREATE TABLE ontology_commit");
        assertThat(migration).contains("ALTER TABLE ontology_proposal");
        assertThat(migration).contains("branch_id UUID");
        assertThat(migration).contains("target_branch VARCHAR(64)");
        assertThat(migration).contains("base_version_no INTEGER");
    }

    @Test
    void foundationSeedDataContainsRequiredM0M1OntologySamples() throws Exception {
        String seed = migrationText("db/migration/V2__seed_foundation_data.sql")
                + "\n"
                + migrationText("db/migration/V5__extend_foundation_seed_data.sql")
                + "\n"
                + migrationText("db/migration/V8__add_audit_menu_item.sql");

        assertThat(seed).contains(
                "'customer'",
                "'order'",
                "'product'",
                "'equipment'",
                "'supplier'",
                "'customer_places_order'",
                "'order_contains_product'",
                "'equipment_belongs_customer'",
                "'supplier_supplies_product'"
        );
        assertThat(seed).contains(
                "'group_company'",
                "'subsidiary'",
                "'project'",
                "'contract'",
                "'budget'",
                "'fund_payment'",
                "'fixed_asset'",
                "'supplier'",
                "'risk_issue'",
                "'group_controls_subsidiary'",
                "'project_has_contract'",
                "'budget_controls_contract'",
                "'contract_triggers_payment'",
                "'payment_forms_asset'",
                "'risk_relates_project'",
                "'risk_relates_contract'",
                "'risk_relates_payment'"
        );
        assertThat(seed).contains(
                "'lineage'",
                "'audit-events'",
                "'审计日志'",
                "'/audit-events'"
        );
    }

    @Test
    void menuSettingsRemovalMigrationDeletesProjectMenuItem() throws Exception {
        String migration = migrationText("db/migration/V13__remove_menu_settings_menu_item.sql");

        assertThat(migration).contains("DELETE FROM menu_item");
        assertThat(migration).contains("item_key = 'menu-settings'");
    }

    @Test
    void systemMenuMigrationCreatesSystemMenuItems() throws Exception {
        String migration = migrationText("db/migration/V14__create_system_menu_items.sql");

        assertThat(migration).contains("CREATE TABLE system_menu_item");
        assertThat(migration).contains("item_key VARCHAR(64) NOT NULL UNIQUE");
        assertThat(migration).contains("'home'");
        assertThat(migration).contains("'audit-events'");
    }

    @Test
    void projectSettingsMenuMigrationAddsManagementEntry() throws Exception {
        String migration = migrationText("db/migration/V22__add_project_settings_menu_item.sql");

        assertThat(migration).contains(
                "INSERT INTO system_menu_item",
                "'project-settings'",
                "'项目设置'",
                "'/project-settings'",
                "'settings'",
                "'admin'",
                "'管理'"
        );
    }

    @Test
    void objectExplorerMenuMigrationAddsEnabledSystemEntry() throws Exception {
        String migration = migrationText("db/migration/V41__add_object_explorer_system_menu_item.sql");

        assertThat(migration).contains(
                "INSERT INTO system_menu_item",
                "'object-sets'",
                "'对象集合'",
                "'/object-sets'",
                "'layers'",
                "'modeling'",
                "'建模'",
                "ON CONFLICT (item_key) DO NOTHING"
        );
    }

    @Test
    void m3LinkRuntimeMigrationCreatesMappingCandidatesLinksAndRetryState() throws Exception {
        String migration = migrationText("db/migration/V42__add_m3_link_runtime.sql");

        assertThat(migration).contains(
                "CREATE TABLE ontology_link_mapping",
                "CREATE TABLE funnel_run_link_candidate",
                "CREATE TABLE object_link",
                "CREATE TABLE unresolved_object_link",
                "CREATE TABLE object_link_change_log",
                "ADD COLUMN link_candidate_count",
                "ADD COLUMN link_created_count",
                "ADD COLUMN link_deleted_count",
                "ADD COLUMN link_pending_count",
                "CHECK (direction IN ('OUTGOING', 'INCOMING'))",
                "CHECK (orphan_policy IN ('DEFER'))",
                "CHECK (status IN ('PENDING', 'RESOLVED'))",
                "uk_object_link_semantic",
                "uk_funnel_link_candidate",
                "idx_unresolved_object_link_due",
                "idx_object_link_outgoing",
                "idx_object_link_incoming"
        );
    }

    @Test
    void aiConversationSoftDeleteMigrationAddsDeletedTimestamp() throws Exception {
        String migration = migrationText("db/migration/V23__soft_delete_ai_conversations.sql");

        assertThat(migration.replace("\r\n", "\n").strip()).isEqualTo("""
                ALTER TABLE ai_conversation
                    ADD COLUMN deleted_at TIMESTAMPTZ NULL;""");
    }

    @Test
    void flywayMigrationVersionsAreUnique() throws Exception {
        Resource[] migrations = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:db/migration/V*__*.sql");
        List<String> versions = Arrays.stream(migrations)
                .map(Resource::getFilename)
                .map(filename -> filename.substring(1, filename.indexOf("__")))
                .toList();

        assertThat(versions).doesNotHaveDuplicates();
    }

    @Test
    void nifiOutputSchemaMigrationCreatesWorkspaceSchemaAndMappingContract() throws Exception {
        String migration = migrationText("db/migration/V18__add_nifi_pipeline_output_schema.sql");

        assertThat(migration).contains(
                "CREATE TABLE pipeline_workspace",
                "external_workspace_id",
                "CREATE TABLE pipeline_output_schema",
                "schema_fingerprint",
                "CREATE TABLE pipeline_output_field",
                "field_fingerprint",
                "CREATE TABLE pipeline_runtime_status_snapshot",
                "ALTER TABLE pipeline_definition",
                "external_process_group_id",
                "ALTER TABLE ontology_mapping",
                "pipeline_output_schema_id",
                "ALTER TABLE ontology_mapping_field",
                "source_output_field_id"
        );
    }

    @Test
    void pipelineDefinitionReferenceRelaxationMigrationExists() throws Exception {
        String migration = migrationText("db/migration/V19__relax_external_pipeline_definition_refs.sql");

        assertThat(migration).contains(
                "ALTER TABLE pipeline_definition",
                "ALTER COLUMN data_source_id DROP NOT NULL",
                "ALTER COLUMN dataset_id DROP NOT NULL"
        );
    }

    @Test
    void externalPipelineRegistrationUniquenessMigrationExists() throws Exception {
        String migration = migrationText("db/migration/V20__add_unique_external_pipeline_registration.sql");

        assertThat(migration).contains(
                "CREATE UNIQUE INDEX uk_pipeline_definition_external_process_group",
                "ON pipeline_definition(project_id, engine, external_process_group_id)"
        );
    }

    @Test
    void userOidcIdentityMigrationExists() throws Exception {
        String migration = migrationText("db/migration/V25__add_user_oidc_identity.sql");

        assertThat(migration).contains(
                "oidc_subject",
                "oidc_issuer",
                "uq_user_account_oidc_identity"
        );
    }

    @Test
    void localOidcIdentityMigrationUsesStableKeycloakSubjects() throws Exception {
        String migration = migrationText("db/migration/V26__stabilize_local_oidc_subjects.sql");

        assertThat(migration).contains(
                "http://localhost:8081/realms/whartonto",
                "'admin'",
                "2a2e2161-2ade-4111-a54f-a3646d8daca8",
                "'designer'",
                "687b43bd-6383-43dc-956d-f9a7328a5fbc",
                "'viewer'",
                "ace6b837-ac91-458b-a47a-108bac4ef585"
        );
    }

    @Test
    void dataFieldSchemaSnapshotVersioningMigrationExists() throws Exception {
        String migration = migrationText("db/migration/V27__version_data_fields_by_schema_snapshot.sql");

        assertThat(migration).contains(
                "ALTER TABLE data_field",
                "ADD COLUMN schema_snapshot_id",
                "DROP CONSTRAINT uk_data_field_code",
                "uk_data_field_snapshot_code"
        );
    }

    @Test
    void authenticationIdentityFoundationMigrationIsAdditiveAndDeterministic() throws Exception {
        String migration = migrationText("db/migration/V28__add_auth_identity_and_session_foundation.sql");

        assertThat(migration).contains(
                "ADD COLUMN security_version",
                "CREATE TABLE user_identity",
                "CREATE TABLE local_credential",
                "CREATE TABLE system_role_assignment",
                "CREATE TABLE auth_runtime_state",
                "CREATE TABLE auth_session_audit",
                "CREATE UNIQUE INDEX uq_user_identity_local_login",
                "CREATE UNIQUE INDEX uq_user_identity_oidc_subject",
                "SET security_version = token_version",
                "CAST(md5('local:' || id::text) AS UUID)",
                "CAST(md5('oidc:' || id::text || ':' || oidc_issuer || ':' || oidc_subject) AS UUID)",
                "INSERT INTO local_credential",
                "INSERT INTO system_role_assignment",
                "NULLIF(BTRIM(oidc_issuer), '') IS NOT NULL",
                "NULLIF(BTRIM(oidc_subject), '') IS NOT NULL",
                "VALUES (1, 'LOCAL', 0)"
        );
    }

    @Test
    void referenceOidcAdminBindingMigrationIsExplicitAndRevokesOldSessions() throws Exception {
        String migration = migrationText("db/migration/V29__bind_reference_oidc_admin.sql");

        assertThat(migration).contains(
                "INSERT INTO user_identity",
                "00000000-0000-0000-0000-000000000001",
                "http://localhost:8081/realms/whartonto",
                "http://host.docker.internal:8081/realms/whartonto",
                "2a2e2161-2ade-4111-a54f-a3646d8daca8",
                "ON CONFLICT (issuer, subject) WHERE identity_type = 'OIDC'",
                "INSERT INTO system_role_assignment",
                "'OIDC'",
                "'SYSTEM_ADMIN'",
                "'whartonto-admin'",
                "UPDATE auth_runtime_state",
                "auth_epoch = auth_epoch + 1"
        );
    }

    @Test
    void authenticationIdentityFoundationTablesExposeRequiredContract() {
        assertColumnsExist("user_account", "security_version");
        assertColumnsDoNotExist("user_account", "oidc_subject", "oidc_issuer");

        assertTableExists(jdbcTemplate, "user_identity");
        assertColumnsExist("user_identity", "user_id", "identity_type", "login_name", "issuer", "subject", "source_status");

        assertTableExists(jdbcTemplate, "local_credential");
        assertColumnsExist("local_credential", "password_hash", "password_algorithm", "credential_version", "force_change");

        assertTableExists(jdbcTemplate, "system_role_assignment");
        assertColumnsExist("system_role_assignment", "user_id", "role_source", "system_role", "assignment_version");

        assertTableExists(jdbcTemplate, "auth_runtime_state");
        assertColumnsExist("auth_runtime_state", "active_strategy", "auth_epoch");
        assertThat(jdbcTemplate.queryForMap("SELECT id, active_strategy, auth_epoch FROM auth_runtime_state WHERE id = 1"))
                .containsEntry("id", 1)
                .containsEntry("active_strategy", "LOCAL")
                .containsEntry("auth_epoch", 0L);

        assertTableExists(jdbcTemplate, "auth_session_audit");
        assertColumnsExist("auth_session_audit", "user_id", "session_id_hash", "event_type", "auth_strategy", "reason");

        assertIndexExists("uq_user_identity_local_login");
        assertIndexDoesNotExist("uq_user_identity_oidc_subject");
    }

    @Test
    @Transactional
    void h2IdentityIndexesAllowRepeatedNullsUsedByPostgreSqlPartialIndexes() {
        jdbcTemplate.update("""
                INSERT INTO user_identity (id, user_id, identity_type, distinguished_name)
                VALUES
                    ('f1000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'LDAP', 'cn=admin,dc=example,dc=org'),
                    ('f1000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', 'LDAP', 'cn=analyst,dc=example,dc=org')
                """);
        jdbcTemplate.update("""
                INSERT INTO user_identity (id, user_id, identity_type, login_name)
                VALUES
                    ('f2000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', 'LOCAL', 'h2-index-admin'),
                    ('f2000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000002', 'LOCAL', 'h2-index-analyst')
                """);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_identity WHERE id IN (?, ?, ?, ?)",
                Integer.class,
                "f1000000-0000-0000-0000-000000000001",
                "f1000000-0000-0000-0000-000000000002",
                "f2000000-0000-0000-0000-000000000001",
                "f2000000-0000-0000-0000-000000000002"
        )).isEqualTo(4);
    }

    @Test
    void integrationControlPlaneTablesExposeRequiredContractColumns() {
        assertTableExists(jdbcTemplate, "data_source");
        assertColumnsExist("data_source", "type", "external_ref_json", "config_version");

        assertTableExists(jdbcTemplate, "data_source_secret");
        assertColumnsExist(
                "data_source_secret",
                "secret_key",
                "secret_ref",
                "secret_format",
                "key_version",
                "updated_at"
        );

        assertTableExists(jdbcTemplate, "data_schema_snapshot");

        assertTableExists(jdbcTemplate, "data_dataset");
        assertColumnsExist("data_dataset", "external_name", "sync_mode");

        assertTableExists(jdbcTemplate, "data_field");
        assertColumnsExist("data_field", "schema_snapshot_id");

        assertTableExists(jdbcTemplate, "ontology_mapping");
        assertColumnsExist("ontology_mapping", "dataset_id", "object_type_id", "schema_snapshot_id");
        assertColumnNotNullable("ontology_mapping", "dataset_id");

        assertTableExists(jdbcTemplate, "ontology_mapping_field");
        assertColumnsExist("ontology_mapping_field", "source_field_id", "field_role", "transform_expression");
        assertColumnNotNullable("ontology_mapping_field", "source_field_id");
    }

    @Test
    void integrationMigrationDefinesRequiredContractColumns() throws Exception {
        String migration = migrationText("db/migration/V9__add_integration_control_plane.sql");

        assertThat(migration).contains(
                "CREATE TABLE data_source",
                "type VARCHAR",
                "engine VARCHAR",
                "external_ref_json",
                "CREATE TABLE data_source_secret",
                "secret_key",
                "UNIQUE (data_source_id, secret_key)",
                "CREATE TABLE data_dataset",
                "external_name",
                "sync_mode VARCHAR",
                "FULL_REFRESH",
                "CREATE TABLE ontology_mapping",
                "object_type_id",
                "schema_snapshot_id",
                "CREATE TABLE ontology_mapping_field",
                "field_role",
                "PROPERTY",
                "transform_expression",
                "CREATE TABLE pipeline_definition",
                "data_source_id",
                "dataset_id",
                "mapping_id",
                "schedule_json",
                "CREATE TABLE pipeline_run",
                "pipeline_id",
                "external_run_id",
                "row_count",
                "error_summary",
                "CREATE TABLE staging_dataset",
                "physical_name",
                "CREATE TABLE lineage_edge",
                "source_node_id VARCHAR",
                "target_node_id VARCHAR"
        );
        assertThat(migration).doesNotContain("DEFAULT 'FULL'", "DEFAULT 'ATTRIBUTE'");
    }

    @Test
    void secureDataSourceSecretMigrationDefinesEncryptionMetadata() throws Exception {
        String migration = migrationText("db/migration/V37__secure_data_source_secrets.sql");

        assertThat(migration).contains(
                "ALTER TABLE data_source",
                "config_version",
                "ALTER TABLE data_source_secret",
                "secret_ref TYPE TEXT",
                "secret_format",
                "AES_GCM_V1",
                "key_version",
                "updated_at"
        );
    }

    @Test
    void dataSourceConnectorMigrationDropsTheLegacyEngineColumn() throws Exception {
        String migration = migrationText("db/migration/V36__drop_data_source_engine.sql");

        assertThat(migration).contains("ALTER TABLE data_source DROP COLUMN engine");
    }

    @Test
    void projectScenarioMigrationDropsTheLegacyBusinessScenarioColumn() throws Exception {
        String migration = migrationText("db/migration/V55__drop_project_scenario.sql");

        assertThat(migration).contains("ALTER TABLE project DROP COLUMN IF EXISTS scenario");
    }

    @Test
    void m3RuntimeMigrationDefinesDatasetLeaseAndObjectRuntimeContracts() throws Exception {
        String migration = migrationText("db/migration/V38__add_m3_object_runtime.sql");

        assertThat(migration).contains(
                "ADD COLUMN locator_json",
                "CREATE TABLE dataset_version",
                "UNIQUE (dataset_id, active_slot)",
                "CREATE TABLE funnel_run",
                "CREATE TABLE funnel_run_object_candidate",
                "UNIQUE (funnel_run_id, primary_key)",
                "CREATE TABLE object_record",
                "UNIQUE (project_id, object_type_id, primary_key)",
                "CREATE TABLE object_change_log",
                "event_id UUID NOT NULL UNIQUE"
        );
    }

    @Test
    void pipelineOutputRunMigrationPinsRunKindAndHydrationMapping() throws Exception {
        String migration = migrationText("db/migration/V39__add_pipeline_output_run_orchestration.sql");

        assertThat(migration).contains(
                "ADD COLUMN run_kind VARCHAR(32) NOT NULL DEFAULT 'EXECUTION'",
                "ADD COLUMN mapping_id UUID REFERENCES ontology_mapping(id) ON DELETE SET NULL",
                "CHECK (run_kind IN ('EXECUTION', 'OUTPUT_BATCH'))",
                "CREATE INDEX idx_pipeline_run_output_history"
        );
    }

    @Test
    void pipelineOutputGuardMigrationEnforcesImmutableOneToOneProvenance() throws Exception {
        String migration = migrationText("db/migration/V40__guard_pipeline_output_provenance.sql");

        assertThat(migration).contains(
                "DROP CONSTRAINT pipeline_run_mapping_id_fkey",
                "FOREIGN KEY (mapping_id) REFERENCES ontology_mapping(id) ON DELETE RESTRICT",
                "CHECK (run_kind <> 'OUTPUT_BATCH' OR mapping_id IS NOT NULL)",
                "UNIQUE (pipeline_run_id)"
        );
    }

    @Test
    void m3IncrementalMigrationDefinesBatchContributionAndLineageContracts() throws Exception {
        String migration = migrationText("db/migration/V43__add_m3_incremental_multisource_lineage.sql");

        assertThat(migration).contains(
                "ADD COLUMN batch_mode",
                "ADD COLUMN predecessor_version_id",
                "ADD COLUMN watermark_json",
                "ADD COLUMN operation_field_id",
                "ADD COLUMN missing_row_policy",
                "ADD COLUMN source_priority",
                "ADD COLUMN conflict_policy",
                "ADD COLUMN operation",
                "ADD COLUMN deleted_count",
                "ADD COLUMN deleted_at",
                "CREATE TABLE object_source_state",
                "CREATE TABLE object_property_contribution",
                "CREATE TABLE object_link_source_state",
                "change_type IN ('CREATED', 'UPDATED', 'DELETED')"
        );
    }

    @Test
    void m3QueryMigrationDefinesSearchOutboxAndObjectSetContracts() throws Exception {
        String migration = migrationText("db/migration/V44__add_m3_query_search_object_sets.sql");

        assertThat(migration).contains(
                "CREATE TABLE object_search_outbox",
                "CREATE TABLE object_set",
                "CREATE TABLE object_set_member",
                "CHECK (operation IN ('UPSERT', 'DELETE'))",
                "CHECK (mode IN ('DYNAMIC', 'STATIC'))",
                "CHECK (visibility IN ('PRIVATE', 'PROJECT'))",
                "UNIQUE (object_record_id, object_version)",
                "PRIMARY KEY (object_set_id, object_record_id)",
                "idx_object_search_outbox_due",
                "idx_object_set_project_visibility"
        );
    }

    @Test
    void m4ActionMigrationDefinesExecutionAndAuditContracts() throws Exception {
        String migration = migrationText("db/migration/V46__add_action_execution.sql");

        assertThat(migration).contains(
                "CREATE TABLE action_type",
                "CREATE TABLE action_run",
                "CREATE TABLE action_run_object_result",
                "CREATE TABLE object_property_edit",
                "CREATE TABLE action_side_effect",
                "CONSTRAINT uk_action_type_project_code UNIQUE (project_id, code)",
                "CONSTRAINT uk_action_run_request UNIQUE (project_id, request_id)",
                "CHECK (status IN ('ACTIVE', 'REVERTED'))",
                "CHECK (status IN ('PENDING', 'DISPATCHED', 'FAILED', 'REJECTED', 'DEAD'))",
                "CHECK (status IN ('SUCCEEDED', 'FAILED', 'SKIPPED'))",
                "idx_object_property_edit_object",
                "idx_action_side_effect_due"
        );
    }

    @Test
    void v47RetiresLegacyActionsMenuItemsOnly() throws Exception {
        String migration = migrationText("db/migration/V47__retire_legacy_actions_menu_item.sql");

        assertThat(migration).contains(
                "UPDATE menu_item",
                "UPDATE system_menu_item",
                "item_key = 'actions'",
                "SET enabled = false"
        );
    }

    @Test
    void v48DropsFunnelOnlyForeignKeysFromPolymorphicChangeLogs() throws Exception {
        String migration = migrationText("db/migration/V48__drop_object_change_log_source_run_fkey.sql");

        assertThat(migration).contains(
                "ALTER TABLE object_change_log",
                "DROP CONSTRAINT IF EXISTS object_change_log_source_run_id_fkey",
                "ALTER TABLE object_link_change_log",
                "DROP CONSTRAINT IF EXISTS object_link_change_log_source_run_id_fkey"
        );
    }

    @Test
    void v49AddsQuiverAnalysisTablesAndMenu() throws Exception {
        String migration = migrationText("db/migration/V49__add_quiver_analysis_dashboard.sql");

        assertThat(migration).contains(
                "CREATE TABLE analysis_context",
                "CREATE TABLE quiver_dashboard",
                "source_type VARCHAR(32) NOT NULL",
                "CONSTRAINT ck_analysis_context_source CHECK (source_type IN ('OBJECT_SET', 'QUERY'))",
                "CONSTRAINT uk_quiver_dashboard_owner_name UNIQUE (project_id, owner_id, name)",
                "CONSTRAINT ck_quiver_dashboard_visibility CHECK (visibility IN ('PRIVATE', 'PROJECT'))",
                "INSERT INTO system_menu_item",
                "'quiver'",
                "'高级分析看板'",
                "'/quiver'"
        );
    }

    /**
     * analysis_context.object_set_id 必须是 CASCADE:同一张表的 ck_analysis_context_source_payload
     * 要求 OBJECT_SET 来源的行 object_set_id 非空,退化成 SET NULL 会让删除对象集永远违反该 CHECK
     * (对象集再也删不掉,且任何项目成员都能通过一次切换看板把对象集锁死)。
     */
    @Test
    void v49CascadesAnalysisContextsWhenTheirObjectSetIsDeleted() throws Exception {
        String migration = migrationText("db/migration/V49__add_quiver_analysis_dashboard.sql");

        assertThat(migration).contains("object_set_id UUID REFERENCES object_set(id) ON DELETE CASCADE");
        assertThat(migration).doesNotContain("object_set_id UUID REFERENCES object_set(id) ON DELETE SET NULL");
    }

    /**
     * V65 移除项目级菜单:menu_item 表被系统菜单(system_menu_item)取代后整体 DROP,
     * 且只允许触碰 menu_item,不允许误伤 system_menu_item。
     */
    @Test
    void v65DropsProjectMenuItemsTableOnly() throws Exception {
        String migration = migrationText("db/migration/V65__remove_project_menu_items.sql");

        assertThat(migration).contains("DROP TABLE IF EXISTS menu_item");
        assertThat(migration).doesNotContain("system_menu_item");
    }

    @Test
    void v66RemovesPipelineLineageAndOidcSchema() throws Exception {
        String migration = migrationText("db/migration/V66__remove_pipeline_lineage_and_oidc.sql");

        assertThat(migration).contains(
                "DELETE FROM system_menu_item",
                "item_key IN ('pipelines', 'lineage')",
                "DROP CONSTRAINT IF EXISTS uq_dataset_version_pipeline_run",
                "DROP COLUMN IF EXISTS pipeline_run_id",
                "DROP TABLE IF EXISTS nifi_gateway_deny_recovery",
                "DROP TABLE IF EXISTS nifi_projection_policy",
                "DROP TABLE IF EXISTS nifi_projection_member",
                "DROP TABLE IF EXISTS nifi_projection_group",
                "DROP TABLE IF EXISTS nifi_projection",
                "DROP TABLE IF EXISTS pipeline_runtime_status_snapshot",
                "DROP TABLE IF EXISTS staging_dataset",
                "DROP TABLE IF EXISTS pipeline_run_log",
                "DROP TABLE IF EXISTS pipeline_run",
                "DROP COLUMN IF EXISTS source_output_field_id",
                "DROP COLUMN IF EXISTS pipeline_output_schema_id",
                "DROP COLUMN IF EXISTS mapping_source_type",
                "DROP TABLE IF EXISTS pipeline_output_field",
                "DROP TABLE IF EXISTS pipeline_output_schema",
                "DROP TABLE IF EXISTS pipeline_definition",
                "DROP TABLE IF EXISTS pipeline_workspace",
                "DROP TABLE IF EXISTS lineage_edge",
                "DELETE FROM system_role_assignment",
                "DELETE FROM user_identity",
                "DROP INDEX IF EXISTS uq_user_identity_oidc_subject",
                "CHECK (identity_type IN ('LOCAL', 'LDAP'))",
                "DROP CONSTRAINT IF EXISTS uq_user_account_oidc_identity",
                "DROP INDEX IF EXISTS uq_user_account_oidc_identity",
                "DROP COLUMN IF EXISTS oidc_subject",
                "DROP COLUMN IF EXISTS oidc_issuer"
        );

        for (String droppedTable : List.of(
                "nifi_gateway_deny_recovery",
                "nifi_projection_policy",
                "nifi_projection_member",
                "nifi_projection_group",
                "nifi_projection",
                "pipeline_runtime_status_snapshot",
                "pipeline_output_field",
                "pipeline_output_schema",
                "staging_dataset",
                "pipeline_run_log",
                "pipeline_run",
                "pipeline_definition",
                "pipeline_workspace",
                "lineage_edge"
        )) {
            assertTableDoesNotExist(jdbcTemplate, droppedTable);
        }

        assertColumnsDoNotExist("dataset_version", "pipeline_run_id");
        assertColumnsDoNotExist("ontology_mapping", "mapping_source_type", "pipeline_output_schema_id");
        assertColumnsDoNotExist("ontology_mapping_field", "source_output_field_id");
        assertColumnsDoNotExist("user_account", "oidc_subject", "oidc_issuer");
    }

    private int flywayChecksum(String resourcePath) throws Exception {
        InputStream stream = getClass().getClassLoader().getResourceAsStream(resourcePath);
        assertThat(stream).as(resourcePath).isNotNull();

        CRC32 crc32 = new CRC32();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            if (line != null) {
                line = stripBom(line);
                do {
                    crc32.update(line.getBytes(StandardCharsets.UTF_8));
                } while ((line = reader.readLine()) != null);
            }
        }
        return (int) crc32.getValue();
    }

    private String migrationText(String resourcePath) throws Exception {
        InputStream stream = getClass().getClassLoader().getResourceAsStream(resourcePath);
        assertThat(stream).as(resourcePath).isNotNull();
        return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }

    private void assertTableExists(JdbcTemplate jdbcTemplate, String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name = LOWER(?)
                        """,
                Integer.class,
                tableName
        );
        assertThat(count).as("table %s exists", tableName).isEqualTo(1);
    }

    private void assertTableDoesNotExist(JdbcTemplate jdbcTemplate, String tableName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name = LOWER(?)
                        """,
                Integer.class,
                tableName
        );
        assertThat(count).as("table %s does not exist", tableName).isZero();
    }

    private void assertColumnsExist(String tableName, String... columnNames) {
        for (String columnName : columnNames) {
            Integer count = jdbcTemplate.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM information_schema.columns
                            WHERE table_schema = 'public'
                              AND table_name = LOWER(?)
                              AND column_name = LOWER(?)
                            """,
                    Integer.class,
                    tableName,
                    columnName
            );
            assertThat(count).as("column %s.%s exists", tableName, columnName).isEqualTo(1);
        }
    }

    private void assertColumnsDoNotExist(String tableName, String... columnNames) {
        for (String columnName : columnNames) {
            Integer count = jdbcTemplate.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM information_schema.columns
                            WHERE table_schema = 'public'
                              AND table_name = LOWER(?)
                              AND column_name = LOWER(?)
                            """,
                    Integer.class,
                    tableName,
                    columnName
            );
            assertThat(count).as("column %s.%s does not exist", tableName, columnName).isZero();
        }
    }

    private void assertColumnNotNullable(String tableName, String columnName) {
        String isNullable = jdbcTemplate.queryForObject(
                """
                        SELECT is_nullable
                        FROM information_schema.columns
                        WHERE table_schema = 'public'
                          AND table_name = LOWER(?)
                          AND column_name = LOWER(?)
                        """,
                String.class,
                tableName,
                columnName
        );
        assertThat(isNullable).as("column %s.%s is not nullable", tableName, columnName).isEqualTo("NO");
    }

    private void assertIndexExists(String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.indexes
                        WHERE table_schema = 'public'
                          AND LOWER(index_name) = LOWER(?)
                        """,
                Integer.class,
                indexName
        );
        assertThat(count).as("index %s exists", indexName).isEqualTo(1);
    }

    private void assertIndexDoesNotExist(String indexName) {
        Integer count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.indexes
                        WHERE table_schema = 'public'
                          AND LOWER(index_name) = LOWER(?)
                        """,
                Integer.class,
                indexName
        );
        assertThat(count).as("index %s does not exist", indexName).isZero();
    }

    private String stripBom(String line) {
        if (!line.isEmpty() && line.charAt(0) == '\ufeff') {
            return line.substring(1);
        }
        return line;
    }
}
