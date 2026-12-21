package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.service.MappingValidationService;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.mapper.OntologyProposalMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class FunnelPreflightService {
    private final DatasetVersionService datasetVersionService;
    private final IntegrationMapper integrationMapper;
    private final OntologyMapper ontologyMapper;
    private final OntologyProposalMapper ontologyProposalMapper;

    public FunnelPreflightService(
            DatasetVersionService datasetVersionService,
            IntegrationMapper integrationMapper,
            OntologyMapper ontologyMapper,
            OntologyProposalMapper ontologyProposalMapper
    ) {
        this.datasetVersionService = datasetVersionService;
        this.integrationMapper = integrationMapper;
        this.ontologyMapper = ontologyMapper;
        this.ontologyProposalMapper = ontologyProposalMapper;
    }

    public FunnelPreflight validate(UUID projectId, UUID datasetVersionId, UUID mappingId) {
        DatasetVersion version = datasetVersionService.requireCommitted(projectId, datasetVersionId);
        OntologyVersion ontologyVersion = ontologyProposalMapper.findLatestVersion(projectId)
                .orElseThrow(() -> new AppException("FUNNEL_ONTOLOGY_VERSION_MISSING", "Published ontology version is required"));
        return validate(projectId, mappingId, version, ontologyVersion);
    }

    public FunnelPreflight validateHydrating(
            UUID projectId,
            UUID datasetVersionId,
            UUID mappingId,
            UUID ontologyVersionId
    ) {
        DatasetVersion version = datasetVersionService.requireHydrating(projectId, datasetVersionId);
        OntologyVersion ontologyVersion = ontologyProposalMapper.findVersion(projectId, ontologyVersionId)
                .orElseThrow(() -> new AppException("FUNNEL_ONTOLOGY_VERSION_MISSING", "Pinned ontology version is missing"));
        return validate(projectId, mappingId, version, ontologyVersion);
    }

    private FunnelPreflight validate(
            UUID projectId,
            UUID mappingId,
            DatasetVersion version,
            OntologyVersion ontologyVersion
    ) {
        OntologyMapping mapping = integrationMapper.findOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        if (mapping.getStatus() != MappingStatus.ACTIVE) {
            throw new AppException("FUNNEL_MAPPING_NOT_READY", "Mapping is not hydration-ready");
        }
        if (!version.getDatasetId().equals(mapping.getDatasetId())
                || !version.getSchemaSnapshotId().equals(mapping.getSchemaSnapshotId())) {
            throw new AppException("FUNNEL_SCHEMA_MISMATCH", "Dataset version and mapping schema do not match");
        }
        OntologyObjectType objectType = ontologyMapper.findObjectType(projectId, mapping.getObjectTypeId())
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        List<OntologyMappingField> mappingFields = integrationMapper.findOntologyMappingFields(projectId, mappingId);
        List<OntologyMappingField> primaryKeys = mappingFields.stream()
                .filter(field -> "PRIMARY_KEY".equals(field.getFieldRole()))
                .toList();
        if (primaryKeys.size() != 1) {
            throw new AppException("FUNNEL_PRIMARY_KEY_INVALID", "Exactly one primary key mapping is required");
        }

        List<DataField> sourceFields = new ArrayList<>();
        List<OntologyProperty> targetProperties = new ArrayList<>();
        for (OntologyMappingField field : mappingFields) {
            if (field.getTransformExpression() != null && !field.getTransformExpression().isBlank()) {
                throw new AppException("FUNNEL_UNSUPPORTED_TRANSFORM", "Transform expressions are not supported in M3.1");
            }
            DataField source = integrationMapper.findField(projectId, field.getSourceFieldId())
                    .orElseThrow(() -> new AppException("FUNNEL_SCHEMA_MISMATCH", "Mapped source field does not exist"));
            if (!version.getDatasetId().equals(source.getDatasetId())
                    || !version.getSchemaSnapshotId().equals(source.getSchemaSnapshotId())) {
                throw new AppException("FUNNEL_SCHEMA_MISMATCH", "Mapped source field does not belong to the dataset version");
            }
            OntologyProperty target = ontologyMapper.findProperty(projectId, field.getTargetPropertyId())
                    .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found"));
            if (!mapping.getObjectTypeId().equals(target.getObjectTypeId())) {
                throw new AppException("FUNNEL_MAPPING_NOT_READY", "Mapped property does not belong to the object type");
            }
            if ("reference".equalsIgnoreCase(target.getDataType())) {
                throw new AppException("FUNNEL_REFERENCE_UNSUPPORTED", "Reference hydration is not supported in M3.1");
            }
            sourceFields.add(source);
            targetProperties.add(target);
        }

        OntologyProperty identityProperty = ontologyMapper.findProperty(projectId, primaryKeys.getFirst().getTargetPropertyId())
                .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Primary key property not found"));
        if (objectType.getPrimaryKeyProperty() == null
                || !objectType.getPrimaryKeyProperty().equals(identityProperty.getCode())) {
            throw new AppException("FUNNEL_PRIMARY_KEY_INVALID", "Mapping primary key must target the object identity property");
        }
        List<OntologyLinkMapping> linkMappings = integrationMapper.findOntologyLinkMappings(projectId, mappingId);
        List<DataField> linkSourceFields = new ArrayList<>();
        for (OntologyLinkMapping linkMapping : linkMappings) {
            if (!"OUTGOING".equals(linkMapping.getDirection()) && !"INCOMING".equals(linkMapping.getDirection())) {
                throw new AppException("FUNNEL_MAPPING_NOT_READY", "Link mapping direction is unsupported");
            }
            if (!"DEFER".equals(linkMapping.getOrphanPolicy())) {
                throw new AppException("FUNNEL_MAPPING_NOT_READY", "Link orphan policy is unsupported");
            }
            DataField source = integrationMapper.findField(projectId, linkMapping.getSourceFieldId())
                    .orElseThrow(() -> new AppException("FUNNEL_SCHEMA_MISMATCH", "Link source field does not exist"));
            if (!version.getDatasetId().equals(source.getDatasetId())
                    || !version.getSchemaSnapshotId().equals(source.getSchemaSnapshotId())) {
                throw new AppException("FUNNEL_SCHEMA_MISMATCH", "Link source field does not belong to the dataset version");
            }
            OntologyProperty referencedIdentity = ontologyMapper.findProperty(
                            projectId,
                            linkMapping.getReferencedIdentityPropertyId()
                    )
                    .orElseThrow(() -> new AppException("FUNNEL_MAPPING_NOT_READY", "Referenced identity property does not exist"));
            if (!linkMapping.getReferencedObjectTypeId().equals(referencedIdentity.getObjectTypeId())) {
                throw new AppException("FUNNEL_MAPPING_NOT_READY", "Referenced identity property belongs to another object type");
            }
            if (!MappingValidationService.isScalarReferenceType(source.getDataType())
                    || !MappingValidationService.isScalarReferenceType(referencedIdentity.getDataType())
                    || !MappingValidationService.isCompatible(source.getDataType(), referencedIdentity.getDataType())) {
                throw new AppException(
                        "FUNNEL_MAPPING_NOT_READY",
                        "Link reference field must be scalar and compatible with the referenced identity"
                );
            }
            linkSourceFields.add(source);
        }
        DataField operationField = null;
        if (mapping.getOperationFieldId() != null) {
            operationField = integrationMapper.findField(projectId, mapping.getOperationFieldId())
                    .orElseThrow(() -> new AppException("FUNNEL_OPERATION_FIELD_MISSING", "Delta operation field does not exist"));
            if (!version.getDatasetId().equals(operationField.getDatasetId())
                    || !version.getSchemaSnapshotId().equals(operationField.getSchemaSnapshotId())) {
                throw new AppException("FUNNEL_SCHEMA_MISMATCH", "Delta operation field does not belong to the dataset version");
            }
        }
        if (version.getBatchMode() == DatasetBatchMode.UPSERT_DELTA && operationField == null) {
            throw new AppException("FUNNEL_OPERATION_FIELD_MISSING", "Delta mapping requires an operation field");
        }
        return new FunnelPreflight(
                version,
                mapping,
                objectType,
                ontologyVersion,
                List.copyOf(mappingFields),
                List.copyOf(sourceFields),
                List.copyOf(targetProperties),
                List.copyOf(linkMappings),
                List.copyOf(linkSourceFields),
                operationField
        );
    }
}
