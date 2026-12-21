package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.ObjectLink;
import com.mgdaas.whartonto.runtime.model.ObjectLinkChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectLinkSourceState;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectLinkPublisher {
    private static final int ENDPOINT_BATCH = 500;

    private final RuntimeMapper runtimeMapper;
    private final IntegrationMapper integrationMapper;
    private final RuntimeBatchWriter batchWriter;

    public ObjectLinkPublisher(
            RuntimeMapper runtimeMapper,
            IntegrationMapper integrationMapper,
            RuntimeBatchWriter batchWriter
    ) {
        this.runtimeMapper = runtimeMapper;
        this.integrationMapper = integrationMapper;
        this.batchWriter = batchWriter;
    }

    public LinkPublicationResult publish(FunnelRun run) {
        List<OntologyLinkMapping> mappings = integrationMapper.findOntologyLinkMappings(
                run.getProjectId(), run.getMappingId()
        );
        mappings.stream()
                .sorted(Comparator.comparing(OntologyLinkMapping::getId))
                .forEach(mapping -> {
                    if (runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId()) == null) {
                        throw new AppException("FUNNEL_MAPPING_NOT_READY", "Link mapping no longer exists");
                    }
                });
        Map<UUID, OntologyLinkMapping> mappingsById = new HashMap<>();
        for (OntologyLinkMapping mapping : mappings) {
            mappingsById.put(mapping.getId(), mapping);
        }
        Map<UUID, Set<LinkIdentity>> expectedByMapping = new HashMap<>();
        long created = 0;
        long pending = 0;
        LocalDateTime now = LocalDateTime.now();
        List<FunnelLinkCandidate> candidates = runtimeMapper.findFunnelLinkCandidates(run.getId());
        // Resolve endpoints in batches: two IN queries per segment per direction beat
        // two point lookups per link candidate (the dominant cost on wide links).
        Map<UUID, Map<String, ObjectRecord>> resolvedByType = new HashMap<>();
        java.util.Set<UUID> sourceTypes = new java.util.LinkedHashSet<>();
        java.util.Set<UUID> targetTypes = new java.util.LinkedHashSet<>();
        Map<UUID, java.util.Set<String>> keysByType = new HashMap<>();
        for (FunnelLinkCandidate candidate : candidates) {
            OntologyLinkMapping mapping = mappingsById.get(candidate.getLinkMappingId());
            if (mapping == null) {
                continue;
            }
            UUID sourceTypeId = "OUTGOING".equals(mapping.getDirection())
                    ? run.getObjectTypeId() : mapping.getReferencedObjectTypeId();
            UUID targetTypeId = "OUTGOING".equals(mapping.getDirection())
                    ? mapping.getReferencedObjectTypeId() : run.getObjectTypeId();
            sourceTypes.add(sourceTypeId);
            targetTypes.add(targetTypeId);
            keysByType.computeIfAbsent(sourceTypeId, ignored -> new java.util.LinkedHashSet<>())
                    .add(candidate.getSourcePrimaryKey());
            keysByType.computeIfAbsent(targetTypeId, ignored -> new java.util.LinkedHashSet<>())
                    .add(candidate.getTargetPrimaryKey());
        }
        for (Map.Entry<UUID, java.util.Set<String>> entry : keysByType.entrySet()) {
            Map<String, ObjectRecord> byKey = new HashMap<>();
            List<String> all = List.copyOf(entry.getValue());
            for (int start = 0; start < all.size(); start += ENDPOINT_BATCH) {
                for (ObjectRecord record : runtimeMapper.findObjectsByPrimaryKeys(
                        run.getProjectId(), entry.getKey(), all.subList(start, Math.min(start + ENDPOINT_BATCH, all.size()))
                )) {
                    byKey.put(record.getPrimaryKey(), record);
                }
            }
            resolvedByType.put(entry.getKey(), byKey);
        }

        List<ObjectLink> newLinks = new ArrayList<>();
        List<ObjectLinkSourceState> newLinkStates = new ArrayList<>();
        List<ObjectLinkChangeLog> newLinkLogs = new ArrayList<>();
        List<UnresolvedObjectLink> unresolvedLinks = new ArrayList<>();
        Set<LinkIdentity> knownLinks = new HashSet<>();
        for (FunnelLinkCandidate candidate : candidates) {
            OntologyLinkMapping mapping = mappingsById.get(candidate.getLinkMappingId());
            if (mapping == null) {
                continue;
            }
            UUID sourceTypeId = "OUTGOING".equals(mapping.getDirection())
                    ? run.getObjectTypeId() : mapping.getReferencedObjectTypeId();
            UUID targetTypeId = "OUTGOING".equals(mapping.getDirection())
                    ? mapping.getReferencedObjectTypeId() : run.getObjectTypeId();
            ObjectRecord source = resolvedByType
                    .getOrDefault(sourceTypeId, Map.of())
                    .get(candidate.getSourcePrimaryKey());
            ObjectRecord target = resolvedByType
                    .getOrDefault(targetTypeId, Map.of())
                    .get(candidate.getTargetPrimaryKey());
            if (source == null || target == null) {
                unresolvedLinks.add(unresolved(run, mapping, candidate, sourceTypeId, targetTypeId, now));
                pending++;
                continue;
            }
            LinkIdentity identity = new LinkIdentity(source.getId(), target.getId());
            expectedByMapping.computeIfAbsent(mapping.getId(), ignored -> new HashSet<>()).add(identity);
            if (knownLinks.add(identity)) {
                ObjectLink link = link(run, mapping, source, target, now);
                newLinks.add(link);
                newLinkStates.add(sourceState(run, mapping, candidate, link, now));
            }
        }
        if (!newLinks.isEmpty()) {
            // Split new identities from existing ones up front: existing links must not
            // receive a second CREATED change log on a retry run (stable event ids embed
            // the run id), they only get their observation refreshed. States for
            // existing links are rebuilt on the STORED row id — a shell id would violate
            // the object_link FK on PostgreSQL (WHONTO-114).
            Map<UUID, List<ObjectLink>> linksByType = new HashMap<>();
            for (ObjectLink link : newLinks) {
                linksByType.computeIfAbsent(link.getLinkTypeId(), ignored -> new ArrayList<>()).add(link);
            }
            List<ObjectLink> trulyNew = new ArrayList<>(newLinks.size());
            List<ObjectLink> alreadyExisting = new ArrayList<>();
            // Candidate payload (primary keys, run/version) keyed by stored identity.
            Map<String, FunnelLinkCandidate> candidateByIdentity = new HashMap<>();
            Map<String, OntologyLinkMapping> mappingByIdentity = new HashMap<>();
            for (FunnelLinkCandidate candidate : candidates) {
                OntologyLinkMapping mapping = mappingsById.get(candidate.getLinkMappingId());
                if (mapping == null) {
                    continue;
                }
                UUID sourceTypeId = "OUTGOING".equals(mapping.getDirection())
                        ? run.getObjectTypeId() : mapping.getReferencedObjectTypeId();
                UUID targetTypeId = "OUTGOING".equals(mapping.getDirection())
                        ? mapping.getReferencedObjectTypeId() : run.getObjectTypeId();
                ObjectRecord source = resolvedByType
                        .getOrDefault(sourceTypeId, Map.of())
                        .get(candidate.getSourcePrimaryKey());
                ObjectRecord target = resolvedByType
                        .getOrDefault(targetTypeId, Map.of())
                        .get(candidate.getTargetPrimaryKey());
                if (source == null || target == null) {
                    continue;
                }
                candidateByIdentity.put(source.getId() + ":" + target.getId(), candidate);
                mappingByIdentity.put(source.getId() + ":" + target.getId(), mapping);
            }
            for (Map.Entry<UUID, List<ObjectLink>> entry : linksByType.entrySet()) {
                List<String[]> identities = entry.getValue().stream()
                        .map(link -> new String[]{link.getSourceObjectId().toString(), link.getTargetObjectId().toString()})
                        .toList();
                Map<String, ObjectLink> existingByKey = batchWriter.findExistingLinks(
                        run.getProjectId(), entry.getKey(), identities
                );
                for (ObjectLink link : entry.getValue()) {
                    String key = link.getSourceObjectId() + ":" + link.getTargetObjectId();
                    ObjectLink stored = existingByKey.get(key);
                    if (stored == null) {
                        trulyNew.add(link);
                    } else {
                        // Re-point the shell at the stored row so states and refresh hit
                        // the real link identity.
                        link.setId(stored.getId());
                        link.setCreatedAt(stored.getCreatedAt());
                        alreadyExisting.add(link);
                    }
                }
            }
            if (!trulyNew.isEmpty()) {
                created += batchWriter.insertObjectLinks(trulyNew);
                batchWriter.upsertObjectLinkSourceStates(statesFor(newLinkStates, trulyNew));
                batchWriter.insertObjectLinkChangeLogs(newLinkLogs(trulyNew, run, now));
            }
            if (!alreadyExisting.isEmpty()) {
                List<ObjectLinkSourceState> existingStates = new ArrayList<>(alreadyExisting.size());
                for (ObjectLink link : alreadyExisting) {
                    String key = link.getSourceObjectId() + ":" + link.getTargetObjectId();
                    FunnelLinkCandidate candidate = candidateByIdentity.get(key);
                    OntologyLinkMapping mapping = mappingByIdentity.get(key);
                    if (candidate != null && mapping != null) {
                        existingStates.add(sourceState(run, mapping, candidate, link, now));
                    }
                }
                batchWriter.upsertObjectLinkSourceStates(existingStates);
                batchWriter.refreshObjectLinkObservations(alreadyExisting);
            }
        }
        if (!unresolvedLinks.isEmpty()) {
            batchWriter.upsertUnresolvedObjectLinks(unresolvedLinks);
        }

        long deleted = 0;
        DatasetBatchMode batchMode = runtimeMapper.findDatasetVersion(run.getProjectId(), run.getDatasetVersionId())
                .map(version -> version.getBatchMode() == null ? DatasetBatchMode.FULL_SNAPSHOT : version.getBatchMode())
                .orElse(DatasetBatchMode.FULL_SNAPSHOT);
        for (OntologyLinkMapping mapping : mappings) {
            if (batchMode == DatasetBatchMode.FULL_SNAPSHOT) {
                Set<LinkIdentity> expected = expectedByMapping.getOrDefault(mapping.getId(), Set.of());
                for (ObjectLink existing : runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())) {
                    if (!expected.contains(new LinkIdentity(existing.getSourceObjectId(), existing.getTargetObjectId()))) {
                        runtimeMapper.deleteObjectLinkSourceState(existing.getId(), mapping.getId());
                        if (runtimeMapper.countObjectLinkSourceStates(existing.getId()) == 0
                                && runtimeMapper.deleteObjectLink(run.getProjectId(), existing.getId()) == 1) {
                            runtimeMapper.insertObjectLinkChangeLog(change(run, existing, "DELETED", now));
                            deleted++;
                        }
                    }
                }
                runtimeMapper.deleteUnresolvedObjectLinksNotInRun(run.getProjectId(), mapping.getId(), run.getId());
            } else {
                for (ObjectLink existing : runtimeMapper.findObjectLinksForDeletedCandidates(
                        run.getProjectId(), mapping.getId(), run.getId(), mapping.getDirection()
                )) {
                    runtimeMapper.deleteObjectLinkSourceState(existing.getId(), mapping.getId());
                    if (runtimeMapper.countObjectLinkSourceStates(existing.getId()) == 0
                            && runtimeMapper.deleteObjectLink(run.getProjectId(), existing.getId()) == 1) {
                        runtimeMapper.insertObjectLinkChangeLog(change(run, existing, "DELETED", now));
                        deleted++;
                    }
                }
            }
        }
        return new LinkPublicationResult(created, deleted, pending);
    }

    private ObjectLinkSourceState sourceState(
            FunnelRun run,
            OntologyLinkMapping mapping,
            FunnelLinkCandidate candidate,
            ObjectLink link,
            LocalDateTime now
    ) {
        ObjectLinkSourceState state = new ObjectLinkSourceState();
        state.setId(UUID.randomUUID());
        state.setProjectId(run.getProjectId());
        state.setObjectLinkId(link.getId());
        state.setLinkMappingId(mapping.getId());
        state.setSourcePrimaryKey(candidate.getSourcePrimaryKey());
        state.setTargetPrimaryKey(candidate.getTargetPrimaryKey());
        state.setSourceVersion(run.getDatasetVersionId());
        state.setSourceRunId(run.getId());
        state.setLastSeenAt(now);
        state.setCreatedAt(now);
        state.setUpdatedAt(now);
        return state;
    }

    private List<ObjectLinkChangeLog> newLinkLogs(List<ObjectLink> links, FunnelRun run, LocalDateTime now) {
        List<ObjectLinkChangeLog> logs = new ArrayList<>(links.size());
        for (ObjectLink link : links) {
            logs.add(change(run, link, "CREATED", now));
        }
        return logs;
    }

    private List<ObjectLinkSourceState> statesFor(List<ObjectLinkSourceState> all, List<ObjectLink> selected) {
        Set<String> selectedIds = new HashSet<>();
        for (ObjectLink link : selected) {
            selectedIds.add(link.getId().toString());
        }
        List<ObjectLinkSourceState> result = new ArrayList<>();
        for (ObjectLinkSourceState state : all) {
            if (selectedIds.contains(state.getObjectLinkId().toString())) {
                result.add(state);
            }
        }
        return result;
    }

    private ObjectLink link(
            FunnelRun run,
            OntologyLinkMapping mapping,
            ObjectRecord source,
            ObjectRecord target,
            LocalDateTime now
    ) {
        ObjectLink link = new ObjectLink();
        link.setId(UUID.randomUUID());
        link.setProjectId(run.getProjectId());
        link.setLinkTypeId(mapping.getLinkTypeId());
        link.setSourceObjectId(source.getId());
        link.setTargetObjectId(target.getId());
        link.setLinkMappingId(mapping.getId());
        link.setSourceVersion(run.getDatasetVersionId());
        link.setCreatedAt(now);
        link.setUpdatedAt(now);
        return link;
    }

    private UnresolvedObjectLink unresolved(
            FunnelRun run,
            OntologyLinkMapping mapping,
            FunnelLinkCandidate candidate,
            UUID sourceTypeId,
            UUID targetTypeId,
            LocalDateTime now
    ) {
        UnresolvedObjectLink unresolved = new UnresolvedObjectLink();
        unresolved.setId(UUID.randomUUID());
        unresolved.setProjectId(run.getProjectId());
        unresolved.setLinkMappingId(mapping.getId());
        unresolved.setLinkTypeId(mapping.getLinkTypeId());
        unresolved.setSourceObjectTypeId(sourceTypeId);
        unresolved.setSourcePrimaryKey(candidate.getSourcePrimaryKey());
        unresolved.setTargetObjectTypeId(targetTypeId);
        unresolved.setTargetPrimaryKey(candidate.getTargetPrimaryKey());
        unresolved.setSourceVersion(run.getDatasetVersionId());
        unresolved.setSourceRunId(run.getId());
        unresolved.setStatus("PENDING");
        unresolved.setAttemptCount(0);
        unresolved.setNextRetryAt(now);
        unresolved.setLastError("Endpoint object is not available");
        unresolved.setCreatedAt(now);
        unresolved.setUpdatedAt(now);
        return unresolved;
    }

    private ObjectLinkChangeLog change(FunnelRun run, ObjectLink link, String type, LocalDateTime now) {
        ObjectLinkChangeLog change = new ObjectLinkChangeLog();
        change.setId(UUID.randomUUID());
        change.setEventId(stableEventId(run.getId(), link, type));
        change.setSourceRunId(run.getId());
        change.setObjectLinkId(link.getId());
        change.setLinkTypeId(link.getLinkTypeId());
        change.setSourceObjectId(link.getSourceObjectId());
        change.setTargetObjectId(link.getTargetObjectId());
        change.setChangeType(type);
        change.setCreatedAt(now);
        return change;
    }

    private UUID stableEventId(UUID runId, ObjectLink link, String type) {
        return UUID.nameUUIDFromBytes((runId + ":" + link.getLinkTypeId() + ":" + link.getSourceObjectId()
                + ":" + link.getTargetObjectId() + ":" + type).getBytes(StandardCharsets.UTF_8));
    }

    private record LinkIdentity(UUID sourceObjectId, UUID targetObjectId) {
    }

    public record LinkPublicationResult(long createdCount, long deletedCount, long pendingCount) {
    }
}
