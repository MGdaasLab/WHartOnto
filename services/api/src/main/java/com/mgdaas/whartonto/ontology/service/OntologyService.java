package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.api.CanvasLayoutRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeRequest;
import com.mgdaas.whartonto.ontology.api.ObjectTypeRequest;
import com.mgdaas.whartonto.ontology.api.PropertyRequest;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.CanvasLayout;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class OntologyService {
    private static final Set<String> DATA_TYPES = Set.of("string", "number", "boolean", "date", "datetime", "enum", "reference", "json");
    private static final Set<String> CARDINALITIES = Set.of("ONE_TO_ONE", "ONE_TO_MANY", "MANY_TO_ONE", "MANY_TO_MANY");

    private final OntologyMapper ontologyMapper;
    private final ProjectService projectService;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;
    private final OntologyDeleteGuard deleteGuard;

    public OntologyService(OntologyMapper ontologyMapper, ProjectService projectService,
            AuditEventService auditEventService, ObjectMapper objectMapper, OntologyDeleteGuard deleteGuard) {
        this.ontologyMapper = ontologyMapper;
        this.projectService = projectService;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
        this.deleteGuard = deleteGuard;
    }

    public List<OntologyObjectType> listObjectTypes(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return ontologyMapper.findObjectTypes(projectId);
    }

    public OntologyObjectType getObjectType(UUID projectId, UUID objectTypeId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return requireObjectType(projectId, objectTypeId);
    }

    @Transactional
    public OntologyObjectType createObjectType(UUID projectId, ObjectTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        ensureObjectCodeAvailable(projectId, null, request.code());
        LocalDateTime now = LocalDateTime.now();
        OntologyObjectType objectType = new OntologyObjectType(
                UUID.randomUUID(),
                projectId,
                request.code(),
                request.name(),
                request.description(),
                request.primaryKeyProperty(),
                "DRAFT",
                actorId,
                now,
                now
        );
        ontologyMapper.insertObjectType(objectType);
        auditEventService.record(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_CREATED", "ontology_object_type", objectType.getId().toString(), "{\"code\":\"" + objectType.getCode() + "\"}");
        return objectType;
    }

    @Transactional
    public OntologyObjectType updateObjectType(UUID projectId, UUID objectTypeId, ObjectTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireObjectType(projectId, objectTypeId);
        ensureObjectCodeAvailable(projectId, objectTypeId, request.code());
        OntologyObjectType objectType = new OntologyObjectType(
                objectTypeId,
                projectId,
                request.code(),
                request.name(),
                request.description(),
                request.primaryKeyProperty(),
                "DRAFT",
                actorId,
                null,
                LocalDateTime.now()
        );
        int updated = ontologyMapper.updateObjectType(objectType);
        if (updated == 0) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        auditEventService.record(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_UPDATED", "ontology_object_type", objectTypeId.toString(), "{\"code\":\"" + request.code() + "\"}");
        return requireObjectType(projectId, objectTypeId);
    }

    @Transactional
    public void deleteObjectType(UUID projectId, UUID objectTypeId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireObjectType(projectId, objectTypeId);
        if (ontologyMapper.countProperties(objectTypeId) > 0 || ontologyMapper.countLinksByObjectType(objectTypeId) > 0) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_IN_USE", "Object type has properties or link types");
        }
        deleteGuard.validateObjectTypeDelete(projectId, objectTypeId, Set.of(), null);
        ontologyMapper.deleteObjectType(projectId, objectTypeId);
        auditEventService.record(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_DELETED", "ontology_object_type", objectTypeId.toString(), "{}");
    }

    public List<OntologyProperty> listProperties(UUID projectId, UUID objectTypeId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        requireObjectType(projectId, objectTypeId);
        return ontologyMapper.findProperties(projectId, objectTypeId);
    }

    @Transactional
    public OntologyProperty createProperty(UUID projectId, UUID objectTypeId, PropertyRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireObjectType(projectId, objectTypeId);
        validateDataType(request.dataType());
        ensurePropertyCodeAvailable(objectTypeId, null, request.code());
        LocalDateTime now = LocalDateTime.now();
        OntologyProperty property = new OntologyProperty(
                UUID.randomUUID(),
                projectId,
                objectTypeId,
                request.code(),
                request.name(),
                request.dataType().toLowerCase(Locale.ROOT),
                request.required(),
                normalizePropertyRuleJson(request.dataType(), request.ruleJson()),
                request.sourceRef(),
                request.sortOrder(),
                now,
                now
        );
        ontologyMapper.insertProperty(property);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPERTY_CREATED", "ontology_property", property.getId().toString(), "{\"code\":\"" + property.getCode() + "\"}");
        return property;
    }

    @Transactional
    public OntologyProperty updateProperty(UUID projectId, UUID propertyId, PropertyRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        OntologyProperty existing = requireProperty(projectId, propertyId);
        validateDataType(request.dataType());
        ensurePropertyCodeAvailable(existing.getObjectTypeId(), propertyId, request.code());
        OntologyProperty property = new OntologyProperty(
                propertyId,
                projectId,
                existing.getObjectTypeId(),
                request.code(),
                request.name(),
                request.dataType().toLowerCase(Locale.ROOT),
                request.required(),
                normalizePropertyRuleJson(request.dataType(), request.ruleJson()),
                request.sourceRef(),
                request.sortOrder(),
                null,
                LocalDateTime.now()
        );
        ontologyMapper.updateProperty(property);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPERTY_UPDATED", "ontology_property", propertyId.toString(), "{\"code\":\"" + property.getCode() + "\"}");
        return requireProperty(projectId, propertyId);
    }

    @Transactional
    public void deleteProperty(UUID projectId, UUID propertyId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireProperty(projectId, propertyId);
        deleteGuard.validatePropertyDelete(projectId, propertyId, null);
        ontologyMapper.deleteProperty(projectId, propertyId);
        auditEventService.record(projectId, actorId, "ONTOLOGY_PROPERTY_DELETED", "ontology_property", propertyId.toString(), "{}");
    }

    public List<OntologyLinkType> listLinkTypes(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return ontologyMapper.findLinkTypes(projectId);
    }

    @Transactional
    public OntologyLinkType createLinkType(UUID projectId, LinkTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        validateLinkRequest(projectId, null, request);
        LocalDateTime now = LocalDateTime.now();
        OntologyLinkType linkType = new OntologyLinkType(
                UUID.randomUUID(),
                projectId,
                request.code(),
                request.name(),
                request.description(),
                request.sourceObjectTypeId(),
                request.targetObjectTypeId(),
                request.cardinality().toUpperCase(Locale.ROOT),
                normalizeJson(request.ruleJson()),
                now,
                now
        );
        ontologyMapper.insertLinkType(linkType);
        auditEventService.record(projectId, actorId, "ONTOLOGY_LINK_TYPE_CREATED", "ontology_link_type", linkType.getId().toString(), "{\"code\":\"" + linkType.getCode() + "\"}");
        return linkType;
    }

    @Transactional
    public OntologyLinkType updateLinkType(UUID projectId, UUID linkTypeId, LinkTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireLinkType(projectId, linkTypeId);
        validateLinkRequest(projectId, linkTypeId, request);
        OntologyLinkType linkType = new OntologyLinkType(
                linkTypeId,
                projectId,
                request.code(),
                request.name(),
                request.description(),
                request.sourceObjectTypeId(),
                request.targetObjectTypeId(),
                request.cardinality().toUpperCase(Locale.ROOT),
                normalizeJson(request.ruleJson()),
                null,
                LocalDateTime.now()
        );
        ontologyMapper.updateLinkType(linkType);
        auditEventService.record(projectId, actorId, "ONTOLOGY_LINK_TYPE_UPDATED", "ontology_link_type", linkTypeId.toString(), "{\"code\":\"" + linkType.getCode() + "\"}");
        return requireLinkType(projectId, linkTypeId);
    }

    @Transactional
    public void deleteLinkType(UUID projectId, UUID linkTypeId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        requireLinkType(projectId, linkTypeId);
        deleteGuard.validateLinkTypeDelete(projectId, linkTypeId, null);
        ontologyMapper.deleteLinkType(projectId, linkTypeId);
        auditEventService.record(projectId, actorId, "ONTOLOGY_LINK_TYPE_DELETED", "ontology_link_type", linkTypeId.toString(), "{}");
    }

    public CanvasLayout getCanvasLayout(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_READ);
        return ontologyMapper.findCanvasLayout(projectId)
                .orElseGet(() -> new CanvasLayout(null, projectId, "{\"nodes\":[],\"edges\":[],\"viewport\":{\"x\":0,\"y\":0,\"zoom\":1}}", null, null));
    }

    @Transactional
    public CanvasLayout saveCanvasLayout(UUID projectId, CanvasLayoutRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        LocalDateTime now = LocalDateTime.now();
        CanvasLayout layout = ontologyMapper.findCanvasLayout(projectId)
                .map(existing -> new CanvasLayout(existing.getId(), projectId, request.layoutJson(), existing.getCreatedAt(), now))
                .orElseGet(() -> new CanvasLayout(UUID.randomUUID(), projectId, request.layoutJson(), now, now));
        if (layout.getCreatedAt() == null || layout.getCreatedAt().equals(now)) {
            ontologyMapper.insertCanvasLayout(layout);
        } else {
            ontologyMapper.updateCanvasLayout(layout);
        }
        auditEventService.record(projectId, actorId, "ONTOLOGY_CANVAS_LAYOUT_SAVED", "canvas_layout", projectId.toString(), "{}");
        return getCanvasLayout(projectId);
    }

    private OntologyObjectType requireObjectType(UUID projectId, UUID objectTypeId) {
        return ontologyMapper.findObjectType(projectId, objectTypeId)
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
    }

    private OntologyProperty requireProperty(UUID projectId, UUID propertyId) {
        return ontologyMapper.findProperty(projectId, propertyId)
                .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found"));
    }

    private OntologyLinkType requireLinkType(UUID projectId, UUID linkTypeId) {
        return ontologyMapper.findLinkType(projectId, linkTypeId)
                .orElseThrow(() -> new AppException("ONTOLOGY_LINK_TYPE_NOT_FOUND", "Link type not found"));
    }

    private void ensureObjectCodeAvailable(UUID projectId, UUID currentId, String code) {
        ontologyMapper.findObjectTypeByCode(projectId, code).ifPresent(existing -> {
            if (currentId == null || !existing.getId().equals(currentId)) {
                throw new AppException("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS", "Object type code already exists");
            }
        });
    }

    private void ensurePropertyCodeAvailable(UUID objectTypeId, UUID currentId, String code) {
        ontologyMapper.findPropertyByCode(objectTypeId, code).ifPresent(existing -> {
            if (currentId == null || !existing.getId().equals(currentId)) {
                throw new AppException("ONTOLOGY_PROPERTY_CODE_EXISTS", "Property code already exists");
            }
        });
    }

    private void validateLinkRequest(UUID projectId, UUID currentId, LinkTypeRequest request) {
        if (!CARDINALITIES.contains(request.cardinality().toUpperCase(Locale.ROOT))) {
            throw new AppException("ONTOLOGY_INVALID_CARDINALITY", "Unsupported link cardinality");
        }
        requireObjectType(projectId, request.sourceObjectTypeId());
        requireObjectType(projectId, request.targetObjectTypeId());
        ontologyMapper.findLinkTypeByCode(projectId, request.code()).ifPresent(existing -> {
            if (currentId == null || !existing.getId().equals(currentId)) {
                throw new AppException("ONTOLOGY_LINK_TYPE_CODE_EXISTS", "Link type code already exists");
            }
        });
    }

    private void validateDataType(String dataType) {
        if (!DATA_TYPES.contains(dataType.toLowerCase(Locale.ROOT))) {
            throw new AppException("ONTOLOGY_INVALID_DATA_TYPE", "Unsupported property data type");
        }
    }

    private String normalizeJson(String json) {
        return json == null || json.isBlank() ? "{}" : json;
    }

    /** enum 属性 ruleJson 键名规范化(values -> enumValues),统一两套历史键名。 */
    private String normalizePropertyRuleJson(String dataType, String ruleJson) {
        return EnumRuleJson.normalize(dataType, normalizeJson(ruleJson), objectMapper);
    }
}
