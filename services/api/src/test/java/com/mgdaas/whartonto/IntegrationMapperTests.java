package com.mgdaas.whartonto;

import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.DataSchemaSnapshot;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceSecret;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraft;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftField;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftLink;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.integration.model.SyncMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class IntegrationMapperTests {
    private static final UUID DRP_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private IntegrationMapper integrationMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM ontology_mapping_draft WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_link_change_log");
        jdbcTemplate.update("DELETE FROM unresolved_object_link WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_link WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM funnel_run_link_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run_object_candidate");
        jdbcTemplate.update("DELETE FROM funnel_run WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM dataset_version WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_link_mapping WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_mapping_field WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_mapping WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_field WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_dataset WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM data_source WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_link_type WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE project_id = ?", DRP_PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", DRP_PROJECT_ID);
    }

    @Test
    void insertsAndFindsDataSourceByProjectAndId() {
        UUID sourceId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        DataSource source = new DataSource(
                sourceId,
                DRP_PROJECT_ID,
                "DRP ERP",
                "drp_erp",
                DataSourceType.POSTGRES,
                "{\"host\":\"localhost\"}",
                "{}",
                "ACTIVE",
                ADMIN_USER_ID,
                now,
                now
        );

        integrationMapper.insertDataSource(source);

        Optional<DataSource> found = integrationMapper.findDataSource(DRP_PROJECT_ID, sourceId);
        assertThat(found).isPresent();
        assertThat(found.get().getCode()).isEqualTo("drp_erp");
    }

    @Test
    void upsertsFindsAndDeletesDataSourceSecrets() {
        LocalDateTime now = LocalDateTime.now();
        UUID sourceId = insertDataSource(now);
        DataSourceSecret secret = new DataSourceSecret(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                sourceId,
                "password",
                "encrypted-one",
                "AES_GCM_V1",
                1,
                now,
                now
        );

        integrationMapper.upsertDataSourceSecret(secret);
        assertThat(integrationMapper.findDataSourceSecrets(DRP_PROJECT_ID, sourceId))
                .singleElement()
                .satisfies(found -> {
                    assertThat(found.getSecretKey()).isEqualTo("password");
                    assertThat(found.getSecretRef()).isEqualTo("encrypted-one");
                    assertThat(found.getSecretFormat()).isEqualTo("AES_GCM_V1");
                    assertThat(found.getKeyVersion()).isEqualTo(1);
                });

        secret.setSecretRef("encrypted-two");
        secret.setUpdatedAt(now.plusMinutes(1));
        integrationMapper.upsertDataSourceSecret(secret);
        assertThat(integrationMapper.findDataSourceSecrets(DRP_PROJECT_ID, sourceId))
                .extracting(DataSourceSecret::getSecretRef)
                .containsExactly("encrypted-two");

        assertThat(integrationMapper.deleteDataSourceSecrets(DRP_PROJECT_ID, sourceId)).isEqualTo(1);
        assertThat(integrationMapper.findDataSourceSecrets(DRP_PROJECT_ID, sourceId)).isEmpty();
    }

    @Test
    void insertsAndFindsOntologyLinkMapping() {
        LocalDateTime now = LocalDateTime.now();
        IntegrationFixture fixture = insertIntegrationFixture(now);
        UUID sourceObjectTypeId = UUID.randomUUID();
        UUID sourcePropertyId = UUID.randomUUID();
        UUID targetObjectTypeId = UUID.randomUUID();
        UUID targetPropertyId = UUID.randomUUID();
        UUID linkTypeId = UUID.randomUUID();
        insertOntologyFixture(sourceObjectTypeId, sourcePropertyId, now);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (
                    id, project_id, code, name, primary_key_property, status, created_by, created_at, updated_at
                ) VALUES (?, ?, 'link_target', 'Link Target', 'target_id', 'PUBLISHED', ?, ?, ?)
                """, targetObjectTypeId, DRP_PROJECT_ID, ADMIN_USER_ID, now, now);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (
                    id, project_id, object_type_id, code, name, data_type, required, rule_json, sort_order, created_at, updated_at
                ) VALUES (?, ?, ?, 'target_id', 'Target ID', 'string', true, '{}', 1, ?, ?)
                """, targetPropertyId, DRP_PROJECT_ID, targetObjectTypeId, now, now);
        jdbcTemplate.update("""
                INSERT INTO ontology_link_type (
                    id, project_id, code, name, source_object_type_id, target_object_type_id, cardinality, rule_json, created_at, updated_at
                ) VALUES (?, ?, 'source_links_target', 'Source links target', ?, ?, 'MANY_TO_ONE', '{}', ?, ?)
                """, linkTypeId, DRP_PROJECT_ID, sourceObjectTypeId, targetObjectTypeId, now, now);
        UUID mappingId = UUID.randomUUID();
        integrationMapper.insertOntologyMapping(new OntologyMapping(
                mappingId,
                DRP_PROJECT_ID,
                fixture.datasetId(),
                sourceObjectTypeId,
                "Link source mapping",
                MappingStatus.DRAFT,
                fixture.snapshotId(),
                ADMIN_USER_ID,
                now,
                now
        ));
        integrationMapper.insertOntologyMappingField(new OntologyMappingField(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                mappingId,
                fixture.fieldId(),
                sourcePropertyId,
                "PRIMARY_KEY",
                null,
                now
        ));
        OntologyLinkMapping linkMapping = new OntologyLinkMapping();
        linkMapping.setId(UUID.randomUUID());
        linkMapping.setProjectId(DRP_PROJECT_ID);
        linkMapping.setMappingId(mappingId);
        linkMapping.setLinkTypeId(linkTypeId);
        linkMapping.setSourceFieldId(fixture.fieldId());
        linkMapping.setDirection("OUTGOING");
        linkMapping.setReferencedObjectTypeId(targetObjectTypeId);
        linkMapping.setReferencedIdentityPropertyId(targetPropertyId);
        linkMapping.setOrphanPolicy("DEFER");
        linkMapping.setCreatedAt(now);

        integrationMapper.insertOntologyLinkMapping(linkMapping);

        assertThat(integrationMapper.findOntologyLinkMappings(DRP_PROJECT_ID, mappingId))
                .singleElement()
                .satisfies(found -> {
                    assertThat(found.getLinkTypeId()).isEqualTo(linkTypeId);
                    assertThat(found.getDirection()).isEqualTo("OUTGOING");
                    assertThat(found.getReferencedIdentityPropertyId()).isEqualTo(targetPropertyId);
                });
    }

    @Test
    void storesOneNormalizedShadowDraftPerActiveMapping() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        IntegrationFixture fixture = insertIntegrationFixture(now);
        UUID objectTypeId = UUID.randomUUID();
        UUID propertyId = UUID.randomUUID();
        insertOntologyFixture(objectTypeId, propertyId, now);
        OntologyMapping mapping = insertActiveMapping(fixture, objectTypeId, propertyId, now);

        OntologyMappingDraft draft = mappingDraft(mapping, fixture.snapshotId(), now);
        integrationMapper.insertOntologyMappingDraft(draft);
        OntologyMappingDraftField field = new OntologyMappingDraftField();
        field.setId(UUID.randomUUID());
        field.setProjectId(DRP_PROJECT_ID);
        field.setDraftId(draft.getId());
        field.setSourceFieldId(fixture.fieldId());
        field.setTargetPropertyId(propertyId);
        field.setFieldRole("PRIMARY_KEY");
        field.setCreatedAt(now);
        integrationMapper.insertOntologyMappingDraftField(field);

        assertThat(integrationMapper.findOntologyMappingDraft(DRP_PROJECT_ID, mapping.getId()))
                .get()
                .satisfies(found -> {
                    assertThat(found.getSchemaSnapshotId()).isEqualTo(fixture.snapshotId());
                    assertThat(found.getBaseMappingUpdatedAt()).isEqualTo(now);
                    assertThat(found.getRebaseWarningsJson()).isEqualTo("[]");
                });
        assertThat(integrationMapper.findOntologyMappingDraftFields(DRP_PROJECT_ID, draft.getId()))
                .singleElement()
                .satisfies(found -> {
                    assertThat(found.getSourceFieldId()).isEqualTo(fixture.fieldId());
                    assertThat(found.getTargetPropertyId()).isEqualTo(propertyId);
                });

        OntologyMappingDraft duplicate = mappingDraft(mapping, fixture.snapshotId(), now.plusSeconds(1));
        assertThatThrownBy(() -> integrationMapper.insertOntologyMappingDraft(duplicate))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void deletingShadowDraftCascadesDraftChildrenButKeepsActiveDefinition() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        IntegrationFixture fixture = insertIntegrationFixture(now);
        UUID sourceObjectTypeId = UUID.randomUUID();
        UUID sourcePropertyId = UUID.randomUUID();
        UUID targetObjectTypeId = UUID.randomUUID();
        UUID targetPropertyId = UUID.randomUUID();
        UUID linkTypeId = UUID.randomUUID();
        insertOntologyFixture(sourceObjectTypeId, sourcePropertyId, now);
        insertTargetAndLinkType(targetObjectTypeId, targetPropertyId, linkTypeId, sourceObjectTypeId, now);
        OntologyMapping mapping = insertActiveMapping(fixture, sourceObjectTypeId, sourcePropertyId, now);
        OntologyMappingDraft draft = mappingDraft(mapping, fixture.snapshotId(), now);
        integrationMapper.insertOntologyMappingDraft(draft);

        OntologyMappingDraftField field = new OntologyMappingDraftField();
        field.setId(UUID.randomUUID());
        field.setProjectId(DRP_PROJECT_ID);
        field.setDraftId(draft.getId());
        field.setSourceFieldId(fixture.fieldId());
        field.setTargetPropertyId(sourcePropertyId);
        field.setFieldRole("PRIMARY_KEY");
        field.setCreatedAt(now);
        integrationMapper.insertOntologyMappingDraftField(field);
        OntologyMappingDraftLink link = new OntologyMappingDraftLink();
        link.setId(UUID.randomUUID());
        link.setProjectId(DRP_PROJECT_ID);
        link.setDraftId(draft.getId());
        link.setLinkTypeId(linkTypeId);
        link.setSourceFieldId(fixture.fieldId());
        link.setDirection("OUTGOING");
        link.setReferencedObjectTypeId(targetObjectTypeId);
        link.setReferencedIdentityPropertyId(targetPropertyId);
        link.setOrphanPolicy("DEFER");
        link.setCreatedAt(now);
        integrationMapper.insertOntologyMappingDraftLink(link);

        assertThat(integrationMapper.deleteOntologyMappingDraft(DRP_PROJECT_ID, mapping.getId())).isEqualTo(1);

        assertThat(integrationMapper.findOntologyMappingDraftFields(DRP_PROJECT_ID, draft.getId())).isEmpty();
        assertThat(integrationMapper.findOntologyMappingDraftLinks(DRP_PROJECT_ID, draft.getId())).isEmpty();
        assertThat(integrationMapper.findOntologyMapping(DRP_PROJECT_ID, mapping.getId())).isPresent();
        assertThat(integrationMapper.findOntologyMappingFields(DRP_PROJECT_ID, mapping.getId())).hasSize(1);
    }

    @Test
    void keepsDataFieldsForMultipleSchemaSnapshots() {
        LocalDateTime now = LocalDateTime.now();
        UUID dataSourceId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID firstSnapshotId = UUID.randomUUID();
        UUID secondSnapshotId = UUID.randomUUID();

        integrationMapper.insertDataSource(new DataSource(
                dataSourceId,
                DRP_PROJECT_ID,
                "Versioned ERP",
                "versioned_erp",
                DataSourceType.POSTGRES,
                "{}",
                "{}",
                "ACTIVE",
                ADMIN_USER_ID,
                now,
                now
        ));
        integrationMapper.insertSchemaSnapshot(new DataSchemaSnapshot(
                firstSnapshotId,
                DRP_PROJECT_ID,
                dataSourceId,
                "{\"version\":1}",
                ADMIN_USER_ID,
                now
        ));
        integrationMapper.insertSchemaSnapshot(new DataSchemaSnapshot(
                secondSnapshotId,
                DRP_PROJECT_ID,
                dataSourceId,
                "{\"version\":2}",
                ADMIN_USER_ID,
                now.plusSeconds(1)
        ));
        integrationMapper.insertDataset(new DataDataset(
                datasetId,
                DRP_PROJECT_ID,
                dataSourceId,
                secondSnapshotId,
                "contract",
                "Contract",
                "TABLE",
                "drp.contract",
                SyncMode.FULL_REFRESH,
                now,
                now
        ));

        integrationMapper.insertField(new DataField(
                UUID.randomUUID(), DRP_PROJECT_ID, datasetId, firstSnapshotId,
                "contract_id", "Contract ID", "STRING", false, 1, "uuid", now
        ));
        integrationMapper.insertField(new DataField(
                UUID.randomUUID(), DRP_PROJECT_ID, datasetId, secondSnapshotId,
                "contract_id", "Contract ID", "STRING", false, 1, "uuid", now
        ));
        integrationMapper.insertField(new DataField(
                UUID.randomUUID(), DRP_PROJECT_ID, datasetId, secondSnapshotId,
                "risk_score", "Risk Score", "DECIMAL", true, 2, "numeric", now
        ));

        assertThat(integrationMapper.findFieldsBySchemaSnapshot(DRP_PROJECT_ID, datasetId, firstSnapshotId))
                .extracting(DataField::getCode)
                .containsExactly("contract_id");
        assertThat(integrationMapper.findFieldsBySchemaSnapshot(DRP_PROJECT_ID, datasetId, secondSnapshotId))
                .extracting(DataField::getCode)
                .containsExactly("contract_id", "risk_score");
        assertThat(integrationMapper.findFields(DRP_PROJECT_ID, datasetId))
                .extracting(DataField::getCode)
                .containsExactly("contract_id", "risk_score");
    }

    private UUID insertDataSource(LocalDateTime now) {
        UUID sourceId = UUID.randomUUID();
        integrationMapper.insertDataSource(new DataSource(
                sourceId,
                DRP_PROJECT_ID,
                "Secret Test Source",
                "secret_test_" + sourceId.toString().substring(0, 8),
                DataSourceType.POSTGRES,
                "{}",
                "{}",
                "ACTIVE",
                ADMIN_USER_ID,
                now,
                now
        ));
        return sourceId;
    }

    private IntegrationFixture insertIntegrationFixture(LocalDateTime now) {
        UUID dataSourceId = UUID.randomUUID();
        DataSource source = new DataSource(
                dataSourceId,
                DRP_PROJECT_ID,
                "Fixture ERP",
                "fixture_erp",
                DataSourceType.POSTGRES,
                "{\"host\":\"localhost\"}",
                "{}",
                "ACTIVE",
                ADMIN_USER_ID,
                now,
                now
        );
        integrationMapper.insertDataSource(source);

        DataSchemaSnapshot snapshot = new DataSchemaSnapshot(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                dataSourceId,
                "{\"datasets\":[]}",
                ADMIN_USER_ID,
                now
        );
        integrationMapper.insertSchemaSnapshot(snapshot);

        DataDataset dataset = new DataDataset(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                dataSourceId,
                snapshot.getId(),
                "contract",
                "Contract",
                "TABLE",
                "drp.contract",
                SyncMode.FULL_REFRESH,
                now,
                now
        );
        integrationMapper.insertDataset(dataset);

        DataField field = new DataField(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                dataset.getId(),
                snapshot.getId(),
                "contract_id",
                "Contract ID",
                "STRING",
                false,
                1,
                "uuid",
                now
        );
        integrationMapper.insertField(field);

        return new IntegrationFixture(dataSourceId, snapshot.getId(), dataset.getId(), field.getId());
    }

    private void insertOntologyFixture(UUID objectTypeId, UUID propertyId, LocalDateTime now) {
        jdbcTemplate.update(
                """
                        INSERT INTO ontology_object_type (
                            id, project_id, code, name, description, primary_key_property, status, created_by, created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                objectTypeId,
                DRP_PROJECT_ID,
                "mapped_contract",
                "Mapped Contract",
                "Test object type",
                "contract_id",
                "DRAFT",
                ADMIN_USER_ID,
                now,
                now
        );
        jdbcTemplate.update(
                """
                        INSERT INTO ontology_property (
                            id, project_id, object_type_id, code, name, data_type, required, rule_json, source_ref, sort_order, created_at, updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                propertyId,
                DRP_PROJECT_ID,
                objectTypeId,
                "contract_id",
                "Contract ID",
                "string",
                true,
                "{}",
                "fixture.contract_id",
                1,
                now,
                now
        );
    }

    private OntologyMapping insertActiveMapping(
            IntegrationFixture fixture,
            UUID objectTypeId,
            UUID propertyId,
            LocalDateTime now
    ) {
        OntologyMapping mapping = new OntologyMapping(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                fixture.datasetId(),
                objectTypeId,
                "Active mapping",
                MappingStatus.ACTIVE,
                fixture.snapshotId(),
                ADMIN_USER_ID,
                now,
                now
        );
        integrationMapper.insertOntologyMapping(mapping);
        integrationMapper.insertOntologyMappingField(new OntologyMappingField(
                UUID.randomUUID(),
                DRP_PROJECT_ID,
                mapping.getId(),
                fixture.fieldId(),
                propertyId,
                "PRIMARY_KEY",
                null,
                now
        ));
        return mapping;
    }

    private OntologyMappingDraft mappingDraft(
            OntologyMapping mapping,
            UUID schemaSnapshotId,
            LocalDateTime now
    ) {
        OntologyMappingDraft draft = new OntologyMappingDraft();
        draft.setId(UUID.randomUUID());
        draft.setProjectId(DRP_PROJECT_ID);
        draft.setMappingId(mapping.getId());
        draft.setSchemaSnapshotId(schemaSnapshotId);
        draft.setName("Active mapping draft");
        draft.setMissingRowPolicy("RETAIN");
        draft.setSourcePriority(0);
        draft.setConflictPolicy("PRIORITY");
        draft.setRebaseWarningsJson("[]");
        draft.setBaseMappingUpdatedAt(mapping.getUpdatedAt());
        draft.setCreatedBy(ADMIN_USER_ID);
        draft.setUpdatedBy(ADMIN_USER_ID);
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        return draft;
    }

    private void insertTargetAndLinkType(
            UUID targetObjectTypeId,
            UUID targetPropertyId,
            UUID linkTypeId,
            UUID sourceObjectTypeId,
            LocalDateTime now
    ) {
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (
                    id, project_id, code, name, primary_key_property, status, created_by, created_at, updated_at
                ) VALUES (?, ?, 'draft_target', 'Draft Target', 'target_id', 'PUBLISHED', ?, ?, ?)
                """, targetObjectTypeId, DRP_PROJECT_ID, ADMIN_USER_ID, now, now);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (
                    id, project_id, object_type_id, code, name, data_type, required, rule_json, sort_order, created_at, updated_at
                ) VALUES (?, ?, ?, 'target_id', 'Target ID', 'string', true, '{}', 1, ?, ?)
                """, targetPropertyId, DRP_PROJECT_ID, targetObjectTypeId, now, now);
        jdbcTemplate.update("""
                INSERT INTO ontology_link_type (
                    id, project_id, code, name, source_object_type_id, target_object_type_id, cardinality, rule_json, created_at, updated_at
                ) VALUES (?, ?, 'draft_source_links_target', 'Draft Source Links Target', ?, ?, 'MANY_TO_ONE', '{}', ?, ?)
                """, linkTypeId, DRP_PROJECT_ID, sourceObjectTypeId, targetObjectTypeId, now, now);
    }

    private record IntegrationFixture(UUID dataSourceId, UUID snapshotId, UUID datasetId, UUID fieldId) {
    }
}
