package com.mgdaas.whartonto.action.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectLink;
import com.mgdaas.whartonto.runtime.model.ObjectLinkChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Foreign-key link maintenance for action edits ("edit the foreign key on the
 * object" semantics). When an action (or its revert, or a hydration
 * re-apply) changes a property that backs an INCOMING link mapping, the
 * corresponding object_link row is upserted or removed so the relationship stays
 * consistent with the merged effective state.
 *
 * <p>State-driven: given the merged effective JSON of the FK-holding object, for
 * every FK property the current reference is resolved and the link adjusted.
 * The FK column holds exactly one value, so previous links for the holder on that
 * link type are replaced, not accumulated.
 */
@Component
public class ActionFkLinkSync {

    private final ActionMapper actionMapper;
    private final RuntimeMapper runtimeMapper;
    private final OntologyMapper ontologyMapper;
    private final ObjectMapper objectMapper;

    public ActionFkLinkSync(ActionMapper actionMapper,
                            RuntimeMapper runtimeMapper,
                            OntologyMapper ontologyMapper,
                            ObjectMapper objectMapper) {
        this.actionMapper = actionMapper;
        this.runtimeMapper = runtimeMapper;
        this.ontologyMapper = ontologyMapper;
        this.objectMapper = objectMapper;
    }

    /** Sync FK-backed links for the FK-holding object against its merged effective state. */
    public void run(UUID runId, ObjectRecord fkHolder, String effectiveJson, LocalDateTime now) {
        JsonNode effective;
        try {
            effective = objectMapper.readTree(effectiveJson == null ? "{}" : effectiveJson);
        } catch (Exception exception) {
            return;
        }
        List<String> propertyCodes = new ArrayList<>();
        effective.fieldNames().forEachRemaining(propertyCodes::add);
        for (String propertyCode : propertyCodes) {
            List<OntologyLinkMapping> mappings = actionMapper.findIncomingLinkMappingsForProperty(
                    fkHolder.getProjectId(), fkHolder.getObjectTypeId(), propertyCode);
            if (mappings.isEmpty()) {
                continue;
            }
            JsonNode fkValue = effective.get(propertyCode);
            for (OntologyLinkMapping mapping : mappings) {
                maintain(runId, mapping, fkHolder, fkValue, now);
            }
        }
    }

    private void maintain(UUID runId, OntologyLinkMapping mapping, ObjectRecord fkHolder,
                          JsonNode fkValue, LocalDateTime now) {
        var linkTypeOpt = ontologyMapper.findLinkType(fkHolder.getProjectId(), mapping.getLinkTypeId());
        if (linkTypeOpt.isEmpty()) {
            return;
        }
        var linkType = linkTypeOpt.get();
        UUID sourceTypeId = linkType.getSourceObjectTypeId();
        UUID targetTypeId = linkType.getTargetObjectTypeId();
        UUID referencedTypeId = mapping.getReferencedObjectTypeId();
        boolean holderIsTarget = targetTypeId.equals(fkHolder.getObjectTypeId());
        if (!(holderIsTarget ? sourceTypeId : targetTypeId).equals(referencedTypeId)) {
            return;
        }

        // FK holds one value: replace any existing links for this holder on this link type
        List<ObjectLink> stale = runtimeMapper.findObjectLinksByHolder(
                fkHolder.getProjectId(), mapping.getLinkTypeId(), fkHolder.getId(),
                holderIsTarget ? "TARGET" : "SOURCE");
        for (ObjectLink existing : stale) {
            if (runtimeMapper.deleteObjectLink(fkHolder.getProjectId(), existing.getId()) == 1) {
                runtimeMapper.insertObjectLinkChangeLog(change(runId, existing, "DELETED", now));
            }
        }

        if (fkValue == null || fkValue.isNull() || fkValue.asText().isBlank()) {
            return;
        }
        ObjectRecord referenced = runtimeMapper.findObject(
                fkHolder.getProjectId(), referencedTypeId, fkValue.asText()).orElse(null);
        if (referenced == null) {
            return;
        }
        ObjectLink link = new ObjectLink();
        link.setId(UUID.randomUUID());
        link.setProjectId(fkHolder.getProjectId());
        link.setLinkTypeId(mapping.getLinkTypeId());
        link.setSourceObjectId(holderIsTarget ? referenced.getId() : fkHolder.getId());
        link.setTargetObjectId(holderIsTarget ? fkHolder.getId() : referenced.getId());
        link.setLinkMappingId(mapping.getId());
        link.setSourceVersion(fkHolder.getSourceVersion());
        link.setCreatedAt(now);
        link.setUpdatedAt(now);
        if (runtimeMapper.insertObjectLinkIfAbsent(link) == 1) {
            runtimeMapper.insertObjectLinkChangeLog(change(runId, link, "CREATED", now));
        }
    }

    private ObjectLinkChangeLog change(UUID runId, ObjectLink link, String type, LocalDateTime now) {
        ObjectLinkChangeLog change = new ObjectLinkChangeLog();
        change.setId(UUID.randomUUID());
        change.setEventId(UUID.nameUUIDFromBytes(
                ("fk-sync:" + runId + ":" + link.getLinkTypeId() + ":" + link.getSourceObjectId()
                        + ":" + link.getTargetObjectId() + ":" + type)
                        .getBytes(StandardCharsets.UTF_8)));
        change.setSourceRunId(runId);
        change.setObjectLinkId(link.getId());
        change.setLinkTypeId(link.getLinkTypeId());
        change.setSourceObjectId(link.getSourceObjectId());
        change.setTargetObjectId(link.getTargetObjectId());
        change.setChangeType(type);
        change.setCreatedAt(now);
        return change;
    }
}
