package com.mgdaas.whartonto.integration.mapper;

import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.DataSchemaSnapshot;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceSecret;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraft;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftField;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftLink;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface IntegrationMapper {
    void insertDataSource(DataSource dataSource);

    Optional<DataSource> findDataSource(@Param("projectId") UUID projectId, @Param("id") UUID id);

    Optional<DataSource> findDataSourceByCode(@Param("projectId") UUID projectId, @Param("code") String code);

    List<DataSource> findDataSources(@Param("projectId") UUID projectId);

    int updateDataSource(DataSource dataSource);

    int deleteDataSource(@Param("projectId") UUID projectId, @Param("id") UUID id);

    void upsertDataSourceSecret(DataSourceSecret secret);

    List<DataSourceSecret> findDataSourceSecrets(
            @Param("projectId") UUID projectId,
            @Param("dataSourceId") UUID dataSourceId
    );

    int deleteDataSourceSecrets(
            @Param("projectId") UUID projectId,
            @Param("dataSourceId") UUID dataSourceId
    );

    List<DataSource> findDataSourcesForSecretMigration();

    int updateDataSourceSanitizedConfig(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("configJson") String configJson,
            @Param("configVersion") int configVersion,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    void insertSchemaSnapshot(DataSchemaSnapshot snapshot);

    void insertDataset(DataDataset dataset);

    int updateDataset(DataDataset dataset);

    Optional<DataDataset> findDatasetBySourceAndCode(
            @Param("projectId") UUID projectId,
            @Param("dataSourceId") UUID dataSourceId,
            @Param("code") String code
    );

    void deleteFieldsByDataset(@Param("projectId") UUID projectId, @Param("datasetId") UUID datasetId);

    void insertField(DataField field);

    List<DataDataset> findDatasets(@Param("projectId") UUID projectId);

    Optional<DataDataset> findDataset(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<DataField> findFields(@Param("projectId") UUID projectId, @Param("datasetId") UUID datasetId);

    List<DataField> findFieldsBySchemaSnapshot(
            @Param("projectId") UUID projectId,
            @Param("datasetId") UUID datasetId,
            @Param("schemaSnapshotId") UUID schemaSnapshotId
    );

    Optional<DataField> findField(@Param("projectId") UUID projectId, @Param("id") UUID id);

    Optional<DataSchemaSnapshot> findSchemaSnapshot(@Param("projectId") UUID projectId, @Param("id") UUID id);

    void insertOntologyMapping(OntologyMapping mapping);

    void insertOntologyMappingField(OntologyMappingField field);

    void insertOntologyMappingDraft(OntologyMappingDraft draft);

    Optional<OntologyMappingDraft> findOntologyMappingDraft(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );

    Optional<OntologyMappingDraft> lockOntologyMappingDraft(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );

    int updateOntologyMappingDraft(OntologyMappingDraft draft);

    void insertOntologyMappingDraftField(OntologyMappingDraftField field);

    List<OntologyMappingDraftField> findOntologyMappingDraftFields(
            @Param("projectId") UUID projectId,
            @Param("draftId") UUID draftId
    );

    int deleteOntologyMappingDraftFields(
            @Param("projectId") UUID projectId,
            @Param("draftId") UUID draftId
    );

    void insertOntologyMappingDraftLink(OntologyMappingDraftLink link);

    List<OntologyMappingDraftLink> findOntologyMappingDraftLinks(
            @Param("projectId") UUID projectId,
            @Param("draftId") UUID draftId
    );

    int deleteOntologyMappingDraftLinks(
            @Param("projectId") UUID projectId,
            @Param("draftId") UUID draftId
    );

    int deleteOntologyMappingDraft(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );

    void insertOntologyLinkMapping(OntologyLinkMapping mapping);

    int updateOntologyLinkMapping(OntologyLinkMapping mapping);

    int deleteOntologyLinkMapping(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    int countOntologyLinkMappingRuntimeReferences(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    List<OntologyLinkMapping> findOntologyLinkMappings(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );

    UUID lockOntologyLinkType(@Param("projectId") UUID projectId, @Param("linkTypeId") UUID linkTypeId);

    int countOtherActiveLinkMappingOwners(
            @Param("projectId") UUID projectId,
            @Param("linkTypeId") UUID linkTypeId,
            @Param("mappingId") UUID mappingId
    );

    List<OntologyMapping> findOntologyMappings(@Param("projectId") UUID projectId);

    List<OntologyMapping> findLegacyMappingDrafts(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("datasetId") UUID datasetId
    );

    int archiveLegacyMappingDrafts(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("datasetId") UUID datasetId,
            @Param("ids") List<UUID> ids,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    Optional<OntologyMapping> findOntologyMapping(@Param("projectId") UUID projectId, @Param("id") UUID id);

    Optional<OntologyMapping> lockOntologyMapping(@Param("projectId") UUID projectId, @Param("id") UUID id);

    List<OntologyMappingField> findOntologyMappingFields(@Param("projectId") UUID projectId, @Param("mappingId") UUID mappingId);

    int updateOntologyMappingDefinition(OntologyMapping mapping);

    int deleteOntologyMappingFields(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );

    int updateOntologyMappingStatus(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("status") MappingStatus status,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int updateOntologyMappingStatusIfCurrent(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id,
            @Param("status") MappingStatus status,
            @Param("expectedStatus") MappingStatus expectedStatus,
            @Param("updatedAt") LocalDateTime updatedAt
    );

    int countOtherActiveMappings(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("mappingId") UUID mappingId
    );

    int countActiveFunnelRunsByMapping(
            @Param("projectId") UUID projectId,
            @Param("mappingId") UUID mappingId
    );
}
