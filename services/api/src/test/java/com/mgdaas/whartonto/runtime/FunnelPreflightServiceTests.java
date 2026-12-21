package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.mapper.OntologyProposalMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.service.DatasetVersionService;
import com.mgdaas.whartonto.runtime.service.FunnelPreflightService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FunnelPreflightServiceTests {

    @Test
    void rejectsStructuredLinkReferenceMetadataBeforeReadingRows() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID schemaSnapshotId = UUID.randomUUID();
        UUID datasetVersionId = UUID.randomUUID();
        UUID mappingId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        UUID referencedObjectTypeId = UUID.randomUUID();
        UUID primaryFieldId = UUID.randomUUID();
        UUID linkFieldId = UUID.randomUUID();
        UUID identityPropertyId = UUID.randomUUID();
        UUID referencedIdentityPropertyId = UUID.randomUUID();

        DatasetVersionService datasetVersionService = mock(DatasetVersionService.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        OntologyMapper ontologyMapper = mock(OntologyMapper.class);
        OntologyProposalMapper ontologyProposalMapper = mock(OntologyProposalMapper.class);
        FunnelPreflightService service = new FunnelPreflightService(
                datasetVersionService, integrationMapper, ontologyMapper, ontologyProposalMapper
        );

        DatasetVersion version = new DatasetVersion();
        version.setId(datasetVersionId);
        version.setDatasetId(datasetId);
        version.setSchemaSnapshotId(schemaSnapshotId);
        when(datasetVersionService.requireCommitted(projectId, datasetVersionId)).thenReturn(version);
        when(ontologyProposalMapper.findLatestVersion(projectId)).thenReturn(Optional.of(new OntologyVersion()));

        OntologyMapping mapping = new OntologyMapping();
        mapping.setId(mappingId);
        mapping.setProjectId(projectId);
        mapping.setDatasetId(datasetId);
        mapping.setSchemaSnapshotId(schemaSnapshotId);
        mapping.setObjectTypeId(objectTypeId);
        mapping.setStatus(MappingStatus.ACTIVE);
        when(integrationMapper.findOntologyMapping(projectId, mappingId)).thenReturn(Optional.of(mapping));
        when(integrationMapper.countOtherActiveMappings(projectId, objectTypeId, mappingId)).thenReturn(0);

        OntologyObjectType objectType = new OntologyObjectType();
        objectType.setId(objectTypeId);
        objectType.setPrimaryKeyProperty("id");
        when(ontologyMapper.findObjectType(projectId, objectTypeId)).thenReturn(Optional.of(objectType));

        OntologyMappingField primary = new OntologyMappingField();
        primary.setSourceFieldId(primaryFieldId);
        primary.setTargetPropertyId(identityPropertyId);
        primary.setFieldRole("PRIMARY_KEY");
        when(integrationMapper.findOntologyMappingFields(projectId, mappingId)).thenReturn(List.of(primary));

        DataField primaryField = field(primaryFieldId, datasetId, schemaSnapshotId, "id", "STRING");
        DataField linkField = field(linkFieldId, datasetId, schemaSnapshotId, "customer", "JSON");
        when(integrationMapper.findField(projectId, primaryFieldId)).thenReturn(Optional.of(primaryField));
        when(integrationMapper.findField(projectId, linkFieldId)).thenReturn(Optional.of(linkField));

        OntologyProperty identity = property(identityPropertyId, objectTypeId, "id", "string");
        OntologyProperty referencedIdentity = property(
                referencedIdentityPropertyId, referencedObjectTypeId, "customer_id", "string"
        );
        when(ontologyMapper.findProperty(projectId, identityPropertyId)).thenReturn(Optional.of(identity));
        when(ontologyMapper.findProperty(projectId, referencedIdentityPropertyId))
                .thenReturn(Optional.of(referencedIdentity));

        OntologyLinkMapping linkMapping = new OntologyLinkMapping();
        linkMapping.setId(UUID.randomUUID());
        linkMapping.setSourceFieldId(linkFieldId);
        linkMapping.setDirection("OUTGOING");
        linkMapping.setOrphanPolicy("DEFER");
        linkMapping.setReferencedObjectTypeId(referencedObjectTypeId);
        linkMapping.setReferencedIdentityPropertyId(referencedIdentityPropertyId);
        when(integrationMapper.findOntologyLinkMappings(projectId, mappingId)).thenReturn(List.of(linkMapping));

        assertThatThrownBy(() -> service.validate(projectId, datasetVersionId, mappingId))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo("FUNNEL_MAPPING_NOT_READY");
    }

    private DataField field(UUID id, UUID datasetId, UUID snapshotId, String code, String type) {
        DataField field = new DataField();
        field.setId(id);
        field.setDatasetId(datasetId);
        field.setSchemaSnapshotId(snapshotId);
        field.setCode(code);
        field.setDataType(type);
        return field;
    }

    private OntologyProperty property(UUID id, UUID objectTypeId, String code, String type) {
        OntologyProperty property = new OntologyProperty();
        property.setId(id);
        property.setObjectTypeId(objectTypeId);
        property.setCode(code);
        property.setDataType(type);
        return property;
    }
}
