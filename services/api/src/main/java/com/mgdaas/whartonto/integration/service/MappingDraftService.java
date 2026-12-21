package com.mgdaas.whartonto.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.integration.api.LinkMappingRequest;
import com.mgdaas.whartonto.integration.api.LinkMappingSummary;
import com.mgdaas.whartonto.integration.api.MappingDraftPreparationResponse;
import com.mgdaas.whartonto.integration.api.MappingDraftSummary;
import com.mgdaas.whartonto.integration.api.MappingDraftWarning;
import com.mgdaas.whartonto.integration.api.MappingFieldRequest;
import com.mgdaas.whartonto.integration.api.MappingFieldSummary;
import com.mgdaas.whartonto.integration.api.MappingSummary;
import com.mgdaas.whartonto.integration.api.MappingValidationResponse;
import com.mgdaas.whartonto.integration.api.UpdateMappingDraftRequest;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraft;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftField;
import com.mgdaas.whartonto.integration.model.OntologyMappingDraftLink;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class MappingDraftService {
    private static final int MAX_WARNINGS = 100;
    private static final int NAME_MAX_LENGTH = 128;
    private static final Set<String> FIELD_ROLES = Set.of(
            "PRIMARY_KEY", "PROPERTY", "REFERENCE_KEY", "EVENT_TIMESTAMP"
    );
    private static final Set<String> LINK_DIRECTIONS = Set.of("OUTGOING", "INCOMING");

    private final IntegrationMapper integrationMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final MappingValidationService mappingValidationService;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public MappingDraftService(
            IntegrationMapper integrationMapper,
            OntologyMapper ontologyMapper,
            ProjectAuthorizationService projectAuthorizationService,
            MappingValidationService mappingValidationService,
            AuditEventService auditEventService,
            ObjectMapper objectMapper
    ) {
        this.integrationMapper = integrationMapper;
        this.ontologyMapper = ontologyMapper;
        this.projectAuthorizationService = projectAuthorizationService;
        this.mappingValidationService = mappingValidationService;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public MappingDraftPreparationResponse prepare(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        OntologyMapping active = integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        requireEditableActiveDatasetMapping(active);
        DataDataset dataset = integrationMapper.findDataset(projectId, active.getDatasetId())
                .orElseThrow(() -> new AppException("DATASET_NOT_FOUND", "Dataset not found"));
        OntologyMappingDraft existing = integrationMapper.findOntologyMappingDraft(projectId, mappingId).orElse(null);
        if (existing != null
                && existing.getSchemaSnapshotId().equals(dataset.getSchemaSnapshotId())
                && Objects.equals(existing.getBaseMappingUpdatedAt(), active.getUpdatedAt())) {
            OntologyMappingDraft draft = existing;
            List<OntologyMappingDraftField> fields = integrationMapper.findOntologyMappingDraftFields(projectId, draft.getId());
            List<OntologyMappingDraftLink> links = integrationMapper.findOntologyMappingDraftLinks(projectId, draft.getId());
            List<MappingDraftWarning> warnings = readWarnings(draft.getRebaseWarningsJson());
            return response(active, draft, fields, links, false, false, draft.getSchemaSnapshotId(), warnings);
        }

        List<OntologyMapping> compatibleLegacyDrafts = existing == null
                ? integrationMapper.findLegacyMappingDrafts(projectId, active.getObjectTypeId(), active.getDatasetId())
                : List.of();
        OntologyMapping legacyDraft = compatibleLegacyDrafts.stream().findFirst().orElse(null);
        boolean staleActiveBase = existing != null
                && !Objects.equals(existing.getBaseMappingUpdatedAt(), active.getUpdatedAt());
        OntologyMapping baseMapping = legacyDraft == null ? active : legacyDraft;

        List<DataField> currentFields = integrationMapper.findFieldsBySchemaSnapshot(
                projectId,
                dataset.getId(),
                dataset.getSchemaSnapshotId()
        );
        Map<String, DataField> currentByCode = new LinkedHashMap<>();
        for (DataField field : currentFields) {
            currentByCode.put(field.getCode(), field);
        }
        List<MappingDraftWarning> warnings = new ArrayList<>();
        if (existing != null) {
            for (MappingDraftWarning warning : readWarnings(existing.getRebaseWarningsJson())) {
                warn(warnings, warning);
            }
        }
        List<OntologyMappingField> baseFields = existing == null
                ? integrationMapper.findOntologyMappingFields(projectId, baseMapping.getId())
                : activeFieldsFromDraft(integrationMapper.findOntologyMappingDraftFields(projectId, existing.getId()), mappingId);
        List<OntologyLinkMapping> baseLinks = existing == null
                ? integrationMapper.findOntologyLinkMappings(projectId, baseMapping.getId())
                : activeLinksFromDraft(integrationMapper.findOntologyMappingDraftLinks(projectId, existing.getId()), mappingId);
        List<OntologyMappingDraftField> rebasedFields = rebaseFields(
                projectId,
                baseFields,
                currentByCode,
                warnings
        );
        List<OntologyMappingDraftLink> rebasedLinks = rebaseLinks(
                projectId,
                baseLinks,
                currentByCode,
                warnings
        );
        UUID baseOperationFieldId = existing == null ? baseMapping.getOperationFieldId() : existing.getOperationFieldId();
        UUID sourceSnapshotId = existing == null ? baseMapping.getSchemaSnapshotId() : existing.getSchemaSnapshotId();
        UUID operationFieldId = rebaseOperationField(projectId, baseOperationFieldId, currentByCode, warnings);
        warnings = pruneResolvedWarnings(projectId, warnings, rebasedFields, rebasedLinks, operationFieldId);
        LocalDateTime now = LocalDateTime.now();
        UUID actorId = CurrentUserContext.requireUserId();
        boolean created = existing == null;
        OntologyMappingDraft draft = created ? new OntologyMappingDraft() : existing;
        if (created) {
            draft.setId(UUID.randomUUID());
            draft.setProjectId(projectId);
            draft.setMappingId(mappingId);
            draft.setName(baseMapping.getName());
            draft.setMissingRowPolicy(baseMapping.getMissingRowPolicy());
            draft.setSourcePriority(baseMapping.getSourcePriority());
            draft.setConflictPolicy(baseMapping.getConflictPolicy());
            draft.setBaseMappingUpdatedAt(active.getUpdatedAt());
            draft.setCreatedBy(actorId);
            draft.setCreatedAt(now);
        }
        draft.setBaseMappingUpdatedAt(active.getUpdatedAt());
        draft.setSchemaSnapshotId(dataset.getSchemaSnapshotId());
        draft.setOperationFieldId(operationFieldId);
        draft.setRebasedFromSchemaSnapshotId(sourceSnapshotId);
        draft.setRebaseWarningsJson(writeWarnings(warnings));
        draft.setUpdatedBy(actorId);
        draft.setUpdatedAt(now);
        if (created) {
            integrationMapper.insertOntologyMappingDraft(draft);
        } else {
            integrationMapper.deleteOntologyMappingDraftFields(projectId, draft.getId());
            integrationMapper.deleteOntologyMappingDraftLinks(projectId, draft.getId());
            if (integrationMapper.updateOntologyMappingDraft(draft) != 1) {
                throw new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found");
            }
        }
        for (OntologyMappingDraftField field : rebasedFields) {
            field.setDraftId(draft.getId());
            integrationMapper.insertOntologyMappingDraftField(field);
        }
        for (OntologyMappingDraftLink link : rebasedLinks) {
            link.setDraftId(draft.getId());
            integrationMapper.insertOntologyMappingDraftLink(link);
        }
        if (!compatibleLegacyDrafts.isEmpty()) {
            integrationMapper.archiveLegacyMappingDrafts(
                    projectId,
                    active.getObjectTypeId(),
                    active.getDatasetId(),
                    compatibleLegacyDrafts.stream().map(OntologyMapping::getId).toList(),
                    now
            );
        }
        boolean rebased = staleActiveBase || !sourceSnapshotId.equals(dataset.getSchemaSnapshotId());
        MappingDraftPreparationResponse response = response(
                active,
                draft,
                rebasedFields,
                rebasedLinks,
                created,
                rebased,
                sourceSnapshotId,
                warnings
        );
        if (created || rebased) {
            auditEventService.record(
                    projectId,
                    actorId,
                    created ? "ONTOLOGY_MAPPING_DRAFT_CREATED" : "ONTOLOGY_MAPPING_DRAFT_REBASED",
                    "ONTOLOGY_MAPPING",
                    mappingId.toString(),
                    auditPayload(Map.of(
                            "mappingId", mappingId.toString(),
                            "sourceSchemaSnapshotId", sourceSnapshotId.toString(),
                            "targetSchemaSnapshotId", draft.getSchemaSnapshotId().toString(),
                            "matchedFieldCount", rebasedFields.size(),
                            "matchedLinkCount", rebasedLinks.size(),
                            "warningCodes", warnings.stream().map(MappingDraftWarning::code).toList()
                    ))
            );
        }
        return response;
    }

    public MappingDraftSummary get(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        OntologyMapping active = integrationMapper.findOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        requireEditableActiveDatasetMapping(active);
        OntologyMappingDraft draft = requireDraft(projectId, mappingId);
        return summary(projectId, draft);
    }

    @Transactional
    public MappingDraftSummary save(UUID projectId, UUID mappingId, UpdateMappingDraftRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        OntologyMapping active = integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        requireEditableActiveDatasetMapping(active);
        OntologyMappingDraft draft = integrationMapper.lockOntologyMappingDraft(projectId, mappingId)
                .orElseThrow(() -> new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found"));
        requireUnchangedBase(active, draft, request.baseMappingUpdatedAt());
        DataDataset dataset = requireCurrentDraftDataset(projectId, active, request.schemaSnapshotId());
        if (!draft.getSchemaSnapshotId().equals(request.schemaSnapshotId())) {
            throw new AppException("MAPPING_DRAFT_OUTDATED", "Mapping draft schema is outdated");
        }

        LocalDateTime now = LocalDateTime.now();
        String name = normalizeName(request.name());
        String missingRowPolicy = normalizePolicy(
                request.missingRowPolicy(), "RETAIN", "missing row policy", Set.of("RETAIN", "DELETE_CONTRIBUTION")
        );
        String conflictPolicy = normalizePolicy(
                request.conflictPolicy(), "PRIORITY", "conflict policy", Set.of("PRIORITY", "REJECT")
        );
        int sourcePriority = request.sourcePriority() == null ? 0 : request.sourcePriority();
        if (sourcePriority < -100000 || sourcePriority > 100000) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Source priority must be between -100000 and 100000");
        }
        List<OntologyMappingDraftField> fields = resolveDraftFields(
                projectId, draft.getId(), active, dataset, request.fields(), now
        );
        List<OntologyMappingDraftLink> links = resolveDraftLinks(
                projectId, draft.getId(), active, dataset, request.linkMappings(), now
        );
        validateOperationField(
                projectId,
                dataset,
                request.schemaSnapshotId(),
                request.operationFieldId(),
                fields,
                links
        );

        draft.setName(name);
        draft.setOperationFieldId(request.operationFieldId());
        draft.setMissingRowPolicy(missingRowPolicy);
        draft.setSourcePriority(sourcePriority);
        draft.setConflictPolicy(conflictPolicy);
        List<MappingDraftWarning> remainingWarnings = pruneResolvedWarnings(
                projectId,
                readWarnings(draft.getRebaseWarningsJson()),
                fields,
                links,
                request.operationFieldId()
        );
        draft.setRebaseWarningsJson(writeWarnings(remainingWarnings));
        draft.setUpdatedBy(actorId);
        draft.setUpdatedAt(now);
        if (integrationMapper.updateOntologyMappingDraft(draft) != 1) {
            throw new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found");
        }
        integrationMapper.deleteOntologyMappingDraftFields(projectId, draft.getId());
        integrationMapper.deleteOntologyMappingDraftLinks(projectId, draft.getId());
        fields.forEach(integrationMapper::insertOntologyMappingDraftField);
        links.forEach(integrationMapper::insertOntologyMappingDraftLink);
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_DRAFT_UPDATED",
                "ONTOLOGY_MAPPING",
                mappingId.toString(),
                auditPayload(Map.of(
                        "mappingId", mappingId.toString(),
                        "schemaSnapshotId", draft.getSchemaSnapshotId().toString(),
                        "fieldCount", fields.size(),
                        "linkMappingCount", links.size(),
                        "warningCodes", remainingWarnings.stream().map(MappingDraftWarning::code).toList()
                ))
        );
        return summary(draft, fields, links, remainingWarnings);
    }

    public MappingValidationResponse validate(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        OntologyMapping active = integrationMapper.findOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        requireEditableActiveDatasetMapping(active);
        OntologyMappingDraft draft = requireDraft(projectId, mappingId);
        List<OntologyMappingDraftField> fields = integrationMapper.findOntologyMappingDraftFields(projectId, draft.getId());
        List<OntologyMappingDraftLink> links = integrationMapper.findOntologyMappingDraftLinks(projectId, draft.getId());
        return mappingValidationService.validate(
                projectId,
                mappingFromDraft(active, draft),
                activeFieldsFromDraft(fields, mappingId),
                activeLinksFromDraft(links, mappingId)
        );
    }

    @Transactional
    public MappingSummary apply(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        OntologyMapping active = integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        requireEditableActiveDatasetMapping(active);
        OntologyMappingDraft draft = integrationMapper.lockOntologyMappingDraft(projectId, mappingId)
                .orElseThrow(() -> new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found"));
        requireUnchangedBase(active, draft, draft.getBaseMappingUpdatedAt());
        requireCurrentDraftDataset(projectId, active, draft.getSchemaSnapshotId());
        if (integrationMapper.countActiveFunnelRunsByMapping(projectId, mappingId) > 0) {
            throw new AppException("MAPPING_UPDATE_ACTIVE_RUN", "Mapping cannot be updated while a hydration run is active");
        }

        List<OntologyMappingDraftField> draftFields = integrationMapper.findOntologyMappingDraftFields(projectId, draft.getId());
        List<OntologyMappingDraftLink> draftLinks = integrationMapper.findOntologyMappingDraftLinks(projectId, draft.getId());
        OntologyMapping updated = mappingFromDraft(active, draft);
        List<OntologyMappingField> fields = activeFieldsFromDraft(draftFields, mappingId);
        List<OntologyLinkMapping> links = activeLinksFromDraft(draftLinks, mappingId);
        MappingValidationResponse validation = mappingValidationService.validate(projectId, updated, fields, links);
        if (!validation.valid()) {
            throw new AppException("MAPPING_VALIDATION_FAILED", "Mapping validation failed");
        }

        UUID sourceSchemaSnapshotId = active.getSchemaSnapshotId();
        LocalDateTime now = LocalDateTime.now();
        updated.setUpdatedAt(now);
        if (integrationMapper.updateOntologyMappingDefinition(updated) != 1) {
            throw new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found");
        }
        integrationMapper.deleteOntologyMappingFields(projectId, mappingId);
        List<OntologyMappingField> appliedFields = new ArrayList<>();
        for (OntologyMappingField field : fields) {
            OntologyMappingField applied = new OntologyMappingField(
                    UUID.randomUUID(), projectId, mappingId, field.getSourceFieldId(), field.getTargetPropertyId(),
                    field.getFieldRole(), field.getTransformExpression(), now
            );
            integrationMapper.insertOntologyMappingField(applied);
            appliedFields.add(applied);
        }
        List<OntologyLinkMapping> appliedLinks = reconcileLinks(projectId, mappingId, links, now);
        if (integrationMapper.deleteOntologyMappingDraft(projectId, mappingId) != 1) {
            throw new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found");
        }
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_DRAFT_APPLIED",
                "ONTOLOGY_MAPPING",
                mappingId.toString(),
                auditPayload(Map.of(
                        "mappingId", mappingId.toString(),
                        "sourceSchemaSnapshotId", sourceSchemaSnapshotId.toString(),
                        "targetSchemaSnapshotId", updated.getSchemaSnapshotId().toString(),
                        "fieldCount", appliedFields.size(),
                        "linkMappingCount", appliedLinks.size()
                ))
        );
        return MappingSummary.from(updated, appliedFields, appliedLinks, false);
    }

    private OntologyMappingDraft requireDraft(UUID projectId, UUID mappingId) {
        return integrationMapper.findOntologyMappingDraft(projectId, mappingId)
                .orElseThrow(() -> new AppException("MAPPING_DRAFT_NOT_FOUND", "Mapping draft not found"));
    }

    private DataDataset requireCurrentDraftDataset(
            UUID projectId,
            OntologyMapping active,
            UUID schemaSnapshotId
    ) {
        DataDataset dataset = integrationMapper.findDataset(projectId, active.getDatasetId())
                .orElseThrow(() -> new AppException("DATASET_NOT_FOUND", "Dataset not found"));
        if (!dataset.getSchemaSnapshotId().equals(schemaSnapshotId)) {
            throw new AppException("MAPPING_DRAFT_OUTDATED", "Mapping draft schema is not current");
        }
        return dataset;
    }

    private void requireUnchangedBase(
            OntologyMapping active,
            OntologyMappingDraft draft,
            LocalDateTime requestedBaseUpdatedAt
    ) {
        if (!Objects.equals(draft.getBaseMappingUpdatedAt(), requestedBaseUpdatedAt)
                || !Objects.equals(active.getUpdatedAt(), draft.getBaseMappingUpdatedAt())) {
            throw new AppException("MAPPING_DRAFT_OUTDATED", "The ACTIVE mapping changed after this draft was created");
        }
    }

    private List<OntologyMappingDraftField> resolveDraftFields(
            UUID projectId,
            UUID draftId,
            OntologyMapping active,
            DataDataset dataset,
            List<MappingFieldRequest> requests,
            LocalDateTime now
    ) {
        Set<UUID> targetPropertyIds = new HashSet<>();
        List<OntologyMappingDraftField> result = new ArrayList<>();
        for (MappingFieldRequest request : requests) {
            if (request.sourceFieldId() == null) {
                throw new AppException("INVALID_MAPPING_REQUEST", "Draft fields require sourceFieldId");
            }
            DataField source = integrationMapper.findField(projectId, request.sourceFieldId())
                    .orElseThrow(() -> new AppException("DATA_FIELD_NOT_FOUND", "Data field not found"));
            if (!dataset.getId().equals(source.getDatasetId())
                    || !dataset.getSchemaSnapshotId().equals(source.getSchemaSnapshotId())) {
                throw new AppException("DATA_FIELD_NOT_FOUND", "Data field not found");
            }
            OntologyProperty target = ontologyMapper.findProperty(projectId, request.targetPropertyId())
                    .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found"));
            if (!active.getObjectTypeId().equals(target.getObjectTypeId())) {
                throw new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found");
            }
            if (!targetPropertyIds.add(target.getId())) {
                throw new AppException("MAPPING_VALIDATION_FAILED", "Mapping validation failed");
            }
            OntologyMappingDraftField field = new OntologyMappingDraftField();
            field.setId(UUID.randomUUID());
            field.setProjectId(projectId);
            field.setDraftId(draftId);
            field.setSourceFieldId(source.getId());
            field.setTargetPropertyId(target.getId());
            field.setFieldRole(normalizeFieldRole(request.fieldRole()));
            field.setTransformExpression(normalizeTransformExpression(request.transformExpression()));
            field.setCreatedAt(now);
            result.add(field);
        }
        return result;
    }

    private List<OntologyMappingDraftLink> resolveDraftLinks(
            UUID projectId,
            UUID draftId,
            OntologyMapping active,
            DataDataset dataset,
            List<LinkMappingRequest> requests,
            LocalDateTime now
    ) {
        Set<UUID> linkTypeIds = new HashSet<>();
        List<OntologyMappingDraftLink> result = new ArrayList<>();
        for (LinkMappingRequest request : requests) {
            if (!linkTypeIds.add(request.linkTypeId())) {
                throw new AppException("MAPPING_VALIDATION_FAILED", "Duplicate link mapping");
            }
            DataField source = integrationMapper.findField(projectId, request.sourceFieldId())
                    .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Link source field not found"));
            if (!dataset.getId().equals(source.getDatasetId())
                    || !dataset.getSchemaSnapshotId().equals(source.getSchemaSnapshotId())) {
                throw new AppException("MAPPING_REFERENCE_INVALID", "Link source field must belong to the mapping dataset version");
            }
            String direction = normalizeDirection(request.direction());
            OntologyLinkType linkType = ontologyMapper.findLinkType(projectId, request.linkTypeId())
                    .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Link type not found"));
            UUID referencedObjectTypeId = referencedObjectType(active.getObjectTypeId(), linkType, direction);
            OntologyObjectType referencedObjectType = ontologyMapper.findObjectType(projectId, referencedObjectTypeId)
                    .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Referenced object type not found"));
            if (referencedObjectType.getPrimaryKeyProperty() == null
                    || referencedObjectType.getPrimaryKeyProperty().isBlank()) {
                throw new AppException("MAPPING_REFERENCE_INVALID", "Referenced object type has no identity property");
            }
            OntologyProperty identityProperty = ontologyMapper.findPropertyByCode(
                            referencedObjectTypeId,
                            referencedObjectType.getPrimaryKeyProperty()
                    )
                    .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Referenced identity property not found"));

            OntologyMappingDraftLink link = new OntologyMappingDraftLink();
            link.setId(UUID.randomUUID());
            link.setProjectId(projectId);
            link.setDraftId(draftId);
            link.setLinkTypeId(linkType.getId());
            link.setSourceFieldId(source.getId());
            link.setDirection(direction);
            link.setReferencedObjectTypeId(referencedObjectTypeId);
            link.setReferencedIdentityPropertyId(identityProperty.getId());
            link.setOrphanPolicy(normalizeOrphanPolicy(request.orphanPolicy()));
            link.setCreatedAt(now);
            result.add(link);
        }
        return result;
    }

    private void validateOperationField(
            UUID projectId,
            DataDataset dataset,
            UUID schemaSnapshotId,
            UUID operationFieldId,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links
    ) {
        if (operationFieldId == null) {
            return;
        }
        DataField operationField = integrationMapper.findField(projectId, operationFieldId)
                .orElseThrow(() -> new AppException("DATA_FIELD_NOT_FOUND", "Data field not found"));
        if (!dataset.getId().equals(operationField.getDatasetId())
                || !schemaSnapshotId.equals(operationField.getSchemaSnapshotId())) {
            throw new AppException("MAPPING_REFERENCE_INVALID", "Operation field must belong to the mapping dataset version");
        }
        if (fields.stream().anyMatch(field -> operationFieldId.equals(field.getSourceFieldId()))) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Operation field cannot also map an ontology property");
        }
        if (links.stream().anyMatch(link -> operationFieldId.equals(link.getSourceFieldId()))) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Operation field cannot also map a relationship");
        }
    }

    private List<MappingDraftWarning> pruneResolvedWarnings(
            UUID projectId,
            List<MappingDraftWarning> warnings,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links,
            UUID operationFieldId
    ) {
        List<MappingDraftWarning> remaining = new ArrayList<>();
        for (MappingDraftWarning warning : warnings) {
            if (!warningResolved(projectId, warning, fields, links, operationFieldId)) {
                warn(remaining, warning);
            }
        }
        return remaining;
    }

    private boolean warningResolved(
            UUID projectId,
            MappingDraftWarning warning,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links,
            UUID operationFieldId
    ) {
        return switch (warning.code()) {
            case "FIELD_NOT_FOUND", "FIELD_TYPE_INCOMPATIBLE" -> propertyWarningResolved(
                    projectId, warning.targetPropertyId(), fields
            );
            case "LINK_FIELD_NOT_FOUND", "LINK_FIELD_TYPE_INCOMPATIBLE" -> linkWarningResolved(
                    projectId, warning.linkTypeId(), links
            );
            case "OPERATION_FIELD_NOT_FOUND" -> operationFieldWarningResolved(
                    projectId, operationFieldId, fields, links
            );
            default -> false;
        };
    }

    private boolean propertyWarningResolved(
            UUID projectId,
            UUID targetPropertyId,
            List<OntologyMappingDraftField> fields
    ) {
        if (targetPropertyId == null) {
            return false;
        }
        OntologyMappingDraftField field = fields.stream()
                .filter(candidate -> targetPropertyId.equals(candidate.getTargetPropertyId()))
                .findFirst()
                .orElse(null);
        if (field == null) {
            return false;
        }
        DataField source = integrationMapper.findField(projectId, field.getSourceFieldId()).orElse(null);
        OntologyProperty target = ontologyMapper.findProperty(projectId, targetPropertyId).orElse(null);
        return source != null
                && target != null
                && MappingValidationService.isCompatible(source.getDataType(), target.getDataType());
    }

    private boolean operationFieldWarningResolved(
            UUID projectId,
            UUID operationFieldId,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links
    ) {
        if (operationFieldId == null || integrationMapper.findField(projectId, operationFieldId).isEmpty()) {
            return false;
        }
        return fields.stream().noneMatch(field -> operationFieldId.equals(field.getSourceFieldId()))
                && links.stream().noneMatch(link -> operationFieldId.equals(link.getSourceFieldId()));
    }

    private boolean linkWarningResolved(
            UUID projectId,
            UUID linkTypeId,
            List<OntologyMappingDraftLink> links
    ) {
        if (linkTypeId == null) {
            return false;
        }
        OntologyMappingDraftLink link = links.stream()
                .filter(candidate -> linkTypeId.equals(candidate.getLinkTypeId()))
                .findFirst()
                .orElse(null);
        if (link == null) {
            return false;
        }
        DataField source = integrationMapper.findField(projectId, link.getSourceFieldId()).orElse(null);
        OntologyProperty identity = ontologyMapper.findProperty(
                projectId, link.getReferencedIdentityPropertyId()
        ).orElse(null);
        return source != null
                && identity != null
                && MappingValidationService.isScalarReferenceType(source.getDataType())
                && MappingValidationService.isScalarReferenceType(identity.getDataType())
                && MappingValidationService.isCompatible(source.getDataType(), identity.getDataType());
    }

    private OntologyMapping mappingFromDraft(OntologyMapping active, OntologyMappingDraft draft) {
        OntologyMapping mapping = new OntologyMapping(
                active.getId(),
                active.getProjectId(),
                active.getDatasetId(),
                active.getObjectTypeId(),
                draft.getName(),
                active.getStatus(),
                draft.getSchemaSnapshotId(),
                active.getCreatedBy(),
                active.getCreatedAt(),
                active.getUpdatedAt()
        );
        mapping.setOperationFieldId(draft.getOperationFieldId());
        mapping.setMissingRowPolicy(draft.getMissingRowPolicy());
        mapping.setSourcePriority(draft.getSourcePriority());
        mapping.setConflictPolicy(draft.getConflictPolicy());
        return mapping;
    }

    private List<OntologyLinkMapping> reconcileLinks(
            UUID projectId,
            UUID mappingId,
            List<OntologyLinkMapping> draftLinks,
            LocalDateTime now
    ) {
        Map<UUID, OntologyLinkMapping> existingByType = new LinkedHashMap<>();
        for (OntologyLinkMapping existing : integrationMapper.findOntologyLinkMappings(projectId, mappingId)) {
            existingByType.put(existing.getLinkTypeId(), existing);
        }
        List<OntologyLinkMapping> result = new ArrayList<>();
        for (OntologyLinkMapping requested : draftLinks) {
            OntologyLinkMapping existing = existingByType.remove(requested.getLinkTypeId());
            OntologyLinkMapping applied = existing == null ? new OntologyLinkMapping() : existing;
            if (existing == null) {
                applied.setId(UUID.randomUUID());
                applied.setProjectId(projectId);
                applied.setMappingId(mappingId);
                applied.setCreatedAt(now);
            }
            applied.setLinkTypeId(requested.getLinkTypeId());
            applied.setSourceFieldId(requested.getSourceFieldId());
            applied.setDirection(requested.getDirection());
            applied.setReferencedObjectTypeId(requested.getReferencedObjectTypeId());
            applied.setReferencedIdentityPropertyId(requested.getReferencedIdentityPropertyId());
            applied.setOrphanPolicy(requested.getOrphanPolicy());
            if (existing == null) {
                integrationMapper.insertOntologyLinkMapping(applied);
            } else if (integrationMapper.updateOntologyLinkMapping(applied) != 1) {
                throw new AppException("MAPPING_REFERENCE_INVALID", "Link mapping no longer exists");
            }
            result.add(applied);
        }
        for (OntologyLinkMapping removed : existingByType.values()) {
            if (integrationMapper.countOntologyLinkMappingRuntimeReferences(projectId, removed.getId()) > 0) {
                throw new AppException(
                        "MAPPING_LINK_REMOVAL_IN_USE",
                        "A relationship mapping with runtime history cannot be removed"
                );
            }
            integrationMapper.deleteOntologyLinkMapping(projectId, removed.getId());
        }
        return result;
    }

    private UUID referencedObjectType(
            UUID mappingObjectTypeId,
            OntologyLinkType linkType,
            String direction
    ) {
        if ("OUTGOING".equals(direction)) {
            if (!mappingObjectTypeId.equals(linkType.getSourceObjectTypeId())) {
                throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping object type is not the Link Type source endpoint");
            }
            return linkType.getTargetObjectTypeId();
        }
        if (!mappingObjectTypeId.equals(linkType.getTargetObjectTypeId())) {
            throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping object type is not the Link Type target endpoint");
        }
        return linkType.getSourceObjectTypeId();
    }

    private String normalizeName(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > NAME_MAX_LENGTH) {
            throw new AppException("INVALID_MAPPING_NAME", "Mapping name is invalid");
        }
        return normalized;
    }

    private String normalizePolicy(String value, String defaultValue, String label, Set<String> supported) {
        String normalized = value == null || value.isBlank()
                ? defaultValue
                : value.trim().toUpperCase(Locale.ROOT);
        if (!supported.contains(normalized)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported " + label + ": " + value);
        }
        return normalized;
    }

    private String normalizeFieldRole(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!FIELD_ROLES.contains(normalized)) {
            throw new AppException("INVALID_MAPPING_FIELD_ROLE", "Unsupported mapping field role: " + value);
        }
        return normalized;
    }

    private String normalizeDirection(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!LINK_DIRECTIONS.contains(normalized)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported link mapping direction: " + value);
        }
        return normalized;
    }

    private String normalizeOrphanPolicy(String value) {
        String normalized = value == null || value.isBlank() ? "DEFER" : value.trim().toUpperCase(Locale.ROOT);
        if (!"DEFER".equals(normalized)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported link orphan policy: " + value);
        }
        return normalized;
    }

    private String normalizeTransformExpression(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private MappingDraftSummary summary(UUID projectId, OntologyMappingDraft draft) {
        return summary(
                draft,
                integrationMapper.findOntologyMappingDraftFields(projectId, draft.getId()),
                integrationMapper.findOntologyMappingDraftLinks(projectId, draft.getId()),
                readWarnings(draft.getRebaseWarningsJson())
        );
    }

    private MappingDraftSummary summary(
            OntologyMappingDraft draft,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links,
            List<MappingDraftWarning> warnings
    ) {
        return new MappingDraftSummary(
                draft.getId(),
                draft.getMappingId(),
                draft.getSchemaSnapshotId(),
                draft.getName(),
                draft.getOperationFieldId(),
                draft.getMissingRowPolicy(),
                draft.getSourcePriority(),
                draft.getConflictPolicy(),
                draft.getRebasedFromSchemaSnapshotId(),
                draft.getBaseMappingUpdatedAt(),
                draft.getUpdatedAt(),
                fields.stream().map(field -> new MappingFieldSummary(
                        field.getId(), field.getSourceFieldId(), field.getTargetPropertyId(),
                        field.getFieldRole(), field.getTransformExpression()
                )).toList(),
                links.stream().map(link -> new LinkMappingSummary(
                        link.getId(), link.getLinkTypeId(), link.getSourceFieldId(), link.getDirection(),
                        link.getReferencedObjectTypeId(), link.getReferencedIdentityPropertyId(), link.getOrphanPolicy()
                )).toList(),
                warnings
        );
    }

    public boolean hasDraft(UUID projectId, UUID mappingId) {
        return integrationMapper.findOntologyMappingDraft(projectId, mappingId).isPresent();
    }

    private void requireEditableActiveDatasetMapping(OntologyMapping mapping) {
        if (mapping.getStatus() != MappingStatus.ACTIVE) {
            throw new AppException("MAPPING_STATUS_INVALID", "Only ACTIVE mappings can have a shadow draft");
        }
    }

    private List<OntologyMappingField> activeFieldsFromDraft(
            List<OntologyMappingDraftField> fields,
            UUID mappingId
    ) {
        return fields.stream().map(field -> new OntologyMappingField(
                field.getId(),
                field.getProjectId(),
                mappingId,
                field.getSourceFieldId(),
                field.getTargetPropertyId(),
                field.getFieldRole(),
                field.getTransformExpression(),
                field.getCreatedAt()
        )).toList();
    }

    private List<OntologyLinkMapping> activeLinksFromDraft(
            List<OntologyMappingDraftLink> links,
            UUID mappingId
    ) {
        List<OntologyLinkMapping> result = new ArrayList<>();
        for (OntologyMappingDraftLink draft : links) {
            OntologyLinkMapping link = new OntologyLinkMapping();
            link.setId(draft.getId());
            link.setProjectId(draft.getProjectId());
            link.setMappingId(mappingId);
            link.setLinkTypeId(draft.getLinkTypeId());
            link.setSourceFieldId(draft.getSourceFieldId());
            link.setDirection(draft.getDirection());
            link.setReferencedObjectTypeId(draft.getReferencedObjectTypeId());
            link.setReferencedIdentityPropertyId(draft.getReferencedIdentityPropertyId());
            link.setOrphanPolicy(draft.getOrphanPolicy());
            link.setCreatedAt(draft.getCreatedAt());
            result.add(link);
        }
        return result;
    }

    private List<OntologyMappingDraftField> rebaseFields(
            UUID projectId,
            List<OntologyMappingField> baseFields,
            Map<String, DataField> currentByCode,
            List<MappingDraftWarning> warnings
    ) {
        List<OntologyMappingDraftField> result = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (OntologyMappingField base : baseFields) {
            DataField source = integrationMapper.findField(projectId, base.getSourceFieldId()).orElse(null);
            String code = source == null ? null : source.getCode();
            DataField current = code == null ? null : currentByCode.get(code);
            if (current == null) {
                warn(warnings, new MappingDraftWarning(
                        "FIELD_NOT_FOUND", code, base.getTargetPropertyId(), null,
                        "当前 Schema 中找不到字段: " + displayCode(code)
                ));
                continue;
            }
            OntologyProperty target = ontologyMapper.findProperty(projectId, base.getTargetPropertyId()).orElse(null);
            if (target == null || !MappingValidationService.isCompatible(current.getDataType(), target.getDataType())) {
                warn(warnings, new MappingDraftWarning(
                        "FIELD_TYPE_INCOMPATIBLE", code, base.getTargetPropertyId(), null,
                        "字段类型与目标属性不兼容: " + displayCode(code)
                ));
                continue;
            }
            OntologyMappingDraftField field = new OntologyMappingDraftField();
            field.setId(UUID.randomUUID());
            field.setProjectId(projectId);
            field.setSourceFieldId(current.getId());
            field.setTargetPropertyId(base.getTargetPropertyId());
            field.setFieldRole(base.getFieldRole());
            field.setTransformExpression(base.getTransformExpression());
            field.setCreatedAt(now);
            result.add(field);
        }
        return result;
    }

    private List<OntologyMappingDraftLink> rebaseLinks(
            UUID projectId,
            List<OntologyLinkMapping> baseLinks,
            Map<String, DataField> currentByCode,
            List<MappingDraftWarning> warnings
    ) {
        List<OntologyMappingDraftLink> result = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (OntologyLinkMapping base : baseLinks) {
            DataField source = integrationMapper.findField(projectId, base.getSourceFieldId()).orElse(null);
            String code = source == null ? null : source.getCode();
            DataField current = code == null ? null : currentByCode.get(code);
            if (current == null) {
                warn(warnings, new MappingDraftWarning(
                        "LINK_FIELD_NOT_FOUND", code, null, base.getLinkTypeId(),
                        "当前 Schema 中找不到关系字段: " + displayCode(code)
                ));
                continue;
            }
            OntologyProperty identity = ontologyMapper.findProperty(
                    projectId,
                    base.getReferencedIdentityPropertyId()
            ).orElse(null);
            if (identity == null
                    || !MappingValidationService.isScalarReferenceType(current.getDataType())
                    || !MappingValidationService.isScalarReferenceType(identity.getDataType())
                    || !MappingValidationService.isCompatible(current.getDataType(), identity.getDataType())) {
                warn(warnings, new MappingDraftWarning(
                        "LINK_FIELD_TYPE_INCOMPATIBLE", code, null, base.getLinkTypeId(),
                        "关系字段类型与目标身份属性不兼容: " + displayCode(code)
                ));
                continue;
            }
            OntologyMappingDraftLink link = new OntologyMappingDraftLink();
            link.setId(UUID.randomUUID());
            link.setProjectId(projectId);
            link.setLinkTypeId(base.getLinkTypeId());
            link.setSourceFieldId(current.getId());
            link.setDirection(base.getDirection());
            link.setReferencedObjectTypeId(base.getReferencedObjectTypeId());
            link.setReferencedIdentityPropertyId(base.getReferencedIdentityPropertyId());
            link.setOrphanPolicy(base.getOrphanPolicy());
            link.setCreatedAt(now);
            result.add(link);
        }
        return result;
    }

    private UUID rebaseOperationField(
            UUID projectId,
            UUID operationFieldId,
            Map<String, DataField> currentByCode,
            List<MappingDraftWarning> warnings
    ) {
        if (operationFieldId == null) {
            return null;
        }
        DataField source = integrationMapper.findField(projectId, operationFieldId).orElse(null);
        String code = source == null ? null : source.getCode();
        DataField current = code == null ? null : currentByCode.get(code);
        if (current != null) {
            return current.getId();
        }
        warn(warnings, new MappingDraftWarning(
                "OPERATION_FIELD_NOT_FOUND", code, null, null,
                "当前 Schema 中找不到操作字段: " + displayCode(code)
        ));
        return null;
    }

    private MappingDraftPreparationResponse response(
            OntologyMapping active,
            OntologyMappingDraft draft,
            List<OntologyMappingDraftField> fields,
            List<OntologyMappingDraftLink> links,
            boolean created,
            boolean rebased,
            UUID sourceSnapshotId,
            List<MappingDraftWarning> warnings
    ) {
        List<MappingFieldSummary> fieldSummaries = fields.stream()
                .map(field -> new MappingFieldSummary(
                        field.getId(), field.getSourceFieldId(), field.getTargetPropertyId(),
                        field.getFieldRole(), field.getTransformExpression()
                ))
                .toList();
        List<LinkMappingSummary> linkSummaries = links.stream()
                .map(link -> new LinkMappingSummary(
                        link.getId(), link.getLinkTypeId(), link.getSourceFieldId(), link.getDirection(),
                        link.getReferencedObjectTypeId(), link.getReferencedIdentityPropertyId(), link.getOrphanPolicy()
                ))
                .toList();
        MappingDraftSummary summary = new MappingDraftSummary(
                draft.getId(), draft.getMappingId(), draft.getSchemaSnapshotId(), draft.getName(),
                draft.getOperationFieldId(), draft.getMissingRowPolicy(), draft.getSourcePriority(),
                draft.getConflictPolicy(), draft.getRebasedFromSchemaSnapshotId(),
                draft.getBaseMappingUpdatedAt(), draft.getUpdatedAt(), fieldSummaries, linkSummaries, warnings
        );
        return new MappingDraftPreparationResponse(
                active.getId(), summary, created, rebased, sourceSnapshotId, draft.getSchemaSnapshotId(),
                fields.size(), links.size(), warnings
        );
    }

    private String displayCode(String code) {
        return code == null || code.isBlank() ? "未知字段" : code;
    }

    private void warn(List<MappingDraftWarning> warnings, MappingDraftWarning warning) {
        boolean duplicate = warnings.stream().anyMatch(existing -> sameWarningIdentity(existing, warning));
        if (!duplicate && warnings.size() < MAX_WARNINGS) {
            warnings.add(warning);
        }
    }

    private boolean sameWarningIdentity(MappingDraftWarning left, MappingDraftWarning right) {
        return Objects.equals(left.code(), right.code())
                && Objects.equals(left.targetPropertyId(), right.targetPropertyId())
                && Objects.equals(left.linkTypeId(), right.linkTypeId())
                && Objects.equals(left.sourceFieldCode(), right.sourceFieldCode());
    }

    private String writeWarnings(List<MappingDraftWarning> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize mapping draft warnings", exception);
        }
    }

    private List<MappingDraftWarning> readWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to deserialize mapping draft warnings", exception);
        }
    }

    private String auditPayload(Map<String, Object> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize mapping draft audit payload", exception);
        }
    }
}
