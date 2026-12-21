package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.service.ActionEditOverlayService;
import com.mgdaas.whartonto.authz.service.MarkingRuleEvaluator;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelCandidate;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.FunnelRunStatus;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.ObjectChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.ObjectSourceState;
import com.mgdaas.whartonto.runtime.model.ObjectPropertyContribution;
import com.mgdaas.whartonto.runtime.search.ObjectSearchOutboxEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ObjectPublisher {
    private final RuntimeMapper runtimeMapper;
    private final DatasetVersionService datasetVersionService;
    private final AuditEventService auditEventService;
    private final ObjectLinkPublisher objectLinkPublisher;
    private final IntegrationMapper integrationMapper;
    private final ObjectMapper objectMapper;
    private final ActionMapper actionMapper;
    private final ActionEditOverlayService actionOverlayService;
    private final com.mgdaas.whartonto.action.service.ActionFkLinkSync actionFkLinkSync;
    private final RuntimeBatchWriter batchWriter;
    private final MarkingRuleEvaluator markingRuleEvaluator;
    private final TransactionTemplate transactionTemplate;
    private final int publishSegmentSize;

    public ObjectPublisher(
            RuntimeMapper runtimeMapper,
            DatasetVersionService datasetVersionService,
            AuditEventService auditEventService,
            ObjectLinkPublisher objectLinkPublisher,
            IntegrationMapper integrationMapper,
            ObjectMapper objectMapper,
            ActionMapper actionMapper,
            ActionEditOverlayService actionOverlayService,
            com.mgdaas.whartonto.action.service.ActionFkLinkSync actionFkLinkSync,
            RuntimeBatchWriter batchWriter,
            MarkingRuleEvaluator markingRuleEvaluator,
            TransactionTemplate transactionTemplate,
            @Value("${whartonto.runtime.funnel.publish-segment-size:5000}") int publishSegmentSize
    ) {
        this.runtimeMapper = runtimeMapper;
        this.datasetVersionService = datasetVersionService;
        this.auditEventService = auditEventService;
        this.objectLinkPublisher = objectLinkPublisher;
        this.integrationMapper = integrationMapper;
        this.objectMapper = objectMapper;
        this.actionMapper = actionMapper;
        this.actionOverlayService = actionOverlayService;
        this.actionFkLinkSync = actionFkLinkSync;
        this.batchWriter = batchWriter;
        this.markingRuleEvaluator = markingRuleEvaluator;
        this.transactionTemplate = transactionTemplate;
        if (publishSegmentSize < 1 || publishSegmentSize > 100_000) {
            throw new IllegalArgumentException("Publish segment size must be from 1 through 100000");
        }
        this.publishSegmentSize = publishSegmentSize;
    }

    public PublicationResult publish(UUID funnelRunId) {
        FunnelRun run = runtimeMapper.findFunnelRunForUpdate(funnelRunId)
                .orElseThrow(() -> new AppException("FUNNEL_RUN_NOT_FOUND", "Funnel run not found"));
        if (run.getStatus() != FunnelRunStatus.RUNNING) {
            throw new AppException("FUNNEL_RUN_INVALID_STATE", "Funnel run is not running");
        }
        OntologyMapping mapping = integrationMapper.findOntologyMapping(run.getProjectId(), run.getMappingId())
                .orElseGet(OntologyMapping::new);
        long total = runtimeMapper.countFunnelCandidates(funnelRunId);
        // Resume anchor lives on the dataset version: retry runs reuse the version,
        // so a fresh attempt must skip candidates already published by a failed one.
        long offset = runtimeMapper.findDatasetVersionPublishedOffset(run.getProjectId(), run.getDatasetVersionId());

        long created = 0;
        long updated = 0;
        long deleted = 0;
        long unchanged = 0;
        while (true) {
            List<FunnelCandidate> candidates = runtimeMapper.findFunnelCandidatesAfter(
                    funnelRunId, offset, publishSegmentSize
            );
            if (candidates.isEmpty()) {
                break;
            }
            // Each segment commits atomically in its own transaction (Template-based:
            // a self-invoked @Transactional would silently run without a proxy).
            SegmentCounters counters = transactionTemplate.execute(status ->
                    publishSegment(run, mapping, candidates));
            if (counters == null) {
                throw new AppException("FUNNEL_PUBLISH_CONFLICT", "Funnel segment publication returned no result");
            }
            created += counters.created();
            updated += counters.updated();
            deleted += counters.deleted();
            unchanged += counters.unchanged();
            offset = candidates.getLast().getSourceRowNumber();
        }

        // Missing-row handling contributes to the same counters as regular publication
        // (FULL_SNAPSHOT + DELETE_CONTRIBUTION policy soft-deletes objects whose
        // contributions vanished in this run's candidates).
        SegmentCounters missingCounters = handleMissingRows(run, mapping);
        updated += missingCounters.updated();
        deleted += missingCounters.deleted();
        unchanged += missingCounters.unchanged();

        ObjectLinkPublisher.LinkPublicationResult linkResult = objectLinkPublisher.publish(run);
        LocalDateTime now = LocalDateTime.now();
        if (runtimeMapper.completeFunnelRun(
                run.getId(), total, created, updated, deleted, unchanged,
                linkResult.createdCount(), linkResult.deletedCount(), linkResult.pendingCount(), now
        ) != 1) {
            throw new AppException("FUNNEL_RUN_INVALID_STATE", "Funnel run could not be completed");
        }
        datasetVersionService.markConsumed(run.getProjectId(), run.getDatasetVersionId(), now);
        auditEventService.record(
                run.getProjectId(),
                run.getCreatedBy(),
                "FUNNEL_RUN_SUCCEEDED",
                "FUNNEL_RUN",
                run.getId().toString(),
                ("{\"readCount\":%d,\"createdCount\":%d,\"updatedCount\":%d,\"deletedCount\":%d,\"unchangedCount\":%d,"
                        + "\"linkCreatedCount\":%d,\"linkDeletedCount\":%d,\"linkPendingCount\":%d}").formatted(
                        total, created, updated, deleted, unchanged,
                        linkResult.createdCount(), linkResult.deletedCount(), linkResult.pendingCount()
                )
        );
        return new PublicationResult(
                total, created, updated, deleted, unchanged,
                linkResult.createdCount(), linkResult.deletedCount(), linkResult.pendingCount()
        );
    }

    private record SegmentCounters(long created, long updated, long deleted, long unchanged) {
        SegmentCounters plus(SegmentCounters other) {
            return new SegmentCounters(
                    created + other.created(),
                    updated + other.updated(),
                    deleted + other.deleted(),
                    unchanged + other.unchanged()
            );
        }
    }

    /**
     * Publishes one segment of candidates in its own transaction. New objects go through
     * the batch fast path (single set of bulk statements, winner flags computed in
     * memory); existing objects keep the original row-by-row logic with optimistic-lock
     * version bumps. The segment commits atomically with its progress offsets.
     *
     * <p>WHONTO-38: after the segment's object writes, marking rules are re-evaluated
     * for the created/updated rows inside the same segment transaction, so a rule hit
     * lands (or rolls back) atomically with the data it marked. Rows that no longer
     * match keep their existing markings — the evaluator only upserts on hit.
     */
    private SegmentCounters publishSegment(
            FunnelRun run,
            OntologyMapping mapping,
            List<FunnelCandidate> candidates
    ) {
        LocalDateTime now = LocalDateTime.now();
        SegmentCounters batchCounters = new SegmentCounters(0, 0, 0, 0);
        List<FunnelCandidate> slowPath = new ArrayList<>();
        List<ObjectRecord> changedRecords = new ArrayList<>();
        // Fast path: candidates whose object does not exist yet (the overwhelming
        // majority on first loads). DELETE operations always take the slow path.
        List<FunnelCandidate> newCandidates = new ArrayList<>();
        Map<String, FunnelCandidate> byPrimaryKey = new LinkedHashMap<>();
        for (FunnelCandidate candidate : candidates) {
            byPrimaryKey.put(candidate.getPrimaryKey(), candidate);
        }
        Map<String, ObjectRecord> existing = findExistingObjects(run, byPrimaryKey.keySet());
        for (FunnelCandidate candidate : candidates) {
            if ("DELETE".equals(candidate.getOperation()) || existing.containsKey(candidate.getPrimaryKey())) {
                slowPath.add(candidate);
            } else {
                newCandidates.add(candidate);
            }
        }
        if (!newCandidates.isEmpty()) {
            batchCounters = publishNewObjects(run, mapping, newCandidates, now, changedRecords);
        }
        SegmentCounters slowCounters = new SegmentCounters(0, 0, 0, 0);
        for (FunnelCandidate candidate : slowPath) {
            ObjectRecord record = existing.get(candidate.getPrimaryKey());
            slowCounters = slowCounters.plus(
                    publishExistingCandidate(run, mapping, candidate, record, now, changedRecords));
        }
        if (!changedRecords.isEmpty()) {
            markingRuleEvaluator.evaluateForObjects(run.getProjectId(), run.getObjectTypeId(), changedRecords);
        }
        long segmentOffset = candidates.getLast().getSourceRowNumber();
        LocalDateTime heartbeatAt = LocalDateTime.now();
        if (runtimeMapper.updateFunnelRunPublishedOffset(run.getId(), segmentOffset, heartbeatAt) != 1) {
            throw new AppException("FUNNEL_RUN_INVALID_STATE", "Funnel run progress could not be recorded");
        }
        runtimeMapper.updateDatasetVersionPublishedOffset(run.getDatasetVersionId(), segmentOffset);
        return batchCounters.plus(slowCounters);
    }

    /** Batch fast path for brand-new objects (WHONTO-113): bulk inserts, winners precomputed. */
    private SegmentCounters publishNewObjects(
            FunnelRun run,
            OntologyMapping mapping,
            List<FunnelCandidate> candidates,
            LocalDateTime now,
            List<ObjectRecord> changedRecords
    ) {
        int priority = mapping.getSourcePriority();
        String conflictPolicy = mapping.getConflictPolicy() == null ? "PRIORITY" : mapping.getConflictPolicy();

        List<ObjectRecord> records = new ArrayList<>(candidates.size());
        List<ObjectSourceState> states = new ArrayList<>(candidates.size());
        List<ObjectPropertyContribution> contributions = new ArrayList<>();
        List<ObjectChangeLog> changeLogs = new ArrayList<>(candidates.size());
        List<ObjectSearchOutboxEvent> searchEvents = new ArrayList<>(candidates.size());

        for (FunnelCandidate candidate : candidates) {
            ObjectRecord record = createRecord(run, candidate, now);
            records.add(record);
            changedRecords.add(record);
            states.add(sourceState(run, mapping, record, candidate, priority, conflictPolicy, now));
            // Contributions carry the winner flag directly: on a brand-new object every
            // mapped property of this mapping is the (only) highest-priority contribution,
            // so the winner pass over stored contributions collapses into nothing.
            JsonNode properties = readJson(candidate.getPropertiesJson());
            properties.fields().forEachRemaining(entry -> {
                ObjectPropertyContribution contribution = new ObjectPropertyContribution();
                contribution.setId(UUID.randomUUID());
                contribution.setProjectId(run.getProjectId());
                contribution.setObjectRecordId(record.getId());
                contribution.setMappingId(run.getMappingId());
                contribution.setPropertyCode(entry.getKey());
                contribution.setValueJson(entry.getValue().toString());
                contribution.setSourceVersion(run.getDatasetVersionId());
                contribution.setSourceRunId(run.getId());
                contribution.setSourcePriority(priority);
                contribution.setConflictPolicy(conflictPolicy);
                contribution.setWinner(true);
                contribution.setCreatedAt(now);
                contribution.setUpdatedAt(now);
                contributions.add(contribution);
            });
            changeLogs.add(change(run, record, candidate, null, "CREATED", now));
            searchEvents.add(searchEvent(record, "UPSERT", now));
        }

        batchWriter.insertObjectRecords(records);
        batchWriter.upsertObjectSourceStates(states);
        batchWriter.insertObjectPropertyContributions(contributions);
        batchWriter.insertObjectChangeLogs(changeLogs);
        batchWriter.insertObjectSearchOutboxEvents(searchEvents);
        return new SegmentCounters(records.size(), 0, 0, 0);
    }

    /** Original row-by-row logic for existing objects and DELETE operations. */
    private SegmentCounters publishExistingCandidate(
            FunnelRun run,
            OntologyMapping mapping,
            FunnelCandidate candidate,
            ObjectRecord preloaded,
            LocalDateTime now,
            List<ObjectRecord> changedRecords
    ) {
        ObjectRecord record = preloaded != null
                ? preloaded
                : runtimeMapper.findObjectForUpdate(
                        run.getProjectId(), run.getObjectTypeId(), candidate.getPrimaryKey()
                ).orElse(null);
        long created = 0;
        long updated = 0;
        long deleted = 0;
        long unchanged = 0;
        if ("DELETE".equals(candidate.getOperation())) {
            if (record == null) {
                return new SegmentCounters(0, 0, 0, 1);
            }
            runtimeMapper.deleteObjectPropertyContributions(record.getId(), run.getMappingId());
            runtimeMapper.deleteObjectSourceState(record.getId(), run.getMappingId());
            MaterializationResult result = materialize(run, record, now);
            enqueueSearch(record, result == MaterializationResult.DELETED ? "DELETE" : "UPSERT", result, now);
            if (result == MaterializationResult.UNCHANGED) unchanged++;
            else if (result == MaterializationResult.DELETED) deleted++;
            else {
                updated++;
                changedRecords.add(record);
            }
        } else if (record == null) {
            // Lost a race with a concurrent insert after the segment pre-read: fall back
            // to the batch semantics via single-row inserts through the mapper.
            ObjectRecord inserted = createRecord(run, candidate, now);
            runtimeMapper.insertObjectRecord(inserted);
            replaceContribution(run, mapping, inserted, candidate, now);
            materialize(run, inserted, now);
            runtimeMapper.insertObjectChangeLog(change(run, inserted, candidate, null, "CREATED", now));
            enqueueSearch(inserted, "UPSERT", MaterializationResult.UPDATED, now);
            created++;
            changedRecords.add(inserted);
        } else {
            replaceContribution(run, mapping, record, candidate, now);
            MaterializationResult result = materialize(run, record, now);
            enqueueSearch(record, result == MaterializationResult.DELETED ? "DELETE" : "UPSERT", result, now);
            if (result == MaterializationResult.UNCHANGED) unchanged++;
            else if (result == MaterializationResult.DELETED) deleted++;
            else {
                updated++;
                changedRecords.add(record);
            }
        }
        return new SegmentCounters(created, updated, deleted, unchanged);
    }

    private Map<String, ObjectRecord> findExistingObjects(FunnelRun run, java.util.Set<String> primaryKeys) {
        Map<String, ObjectRecord> byKey = new LinkedHashMap<>();
        if (primaryKeys.isEmpty()) {
            return byKey;
        }
        for (List<String> chunk : chunkKeys(primaryKeys)) {
            for (ObjectRecord record : runtimeMapper.findObjectsByPrimaryKeys(
                    run.getProjectId(), run.getObjectTypeId(), chunk
            )) {
                byKey.put(record.getPrimaryKey(), record);
            }
        }
        return byKey;
    }

    private static List<List<String>> chunkKeys(java.util.Set<String> keys) {
        List<String> all = List.copyOf(keys);
        List<List<String>> chunks = new ArrayList<>();
        int max = 500;
        for (int start = 0; start < all.size(); start += max) {
            chunks.add(all.subList(start, Math.min(start + max, all.size())));
        }
        return chunks;
    }

    private ObjectSourceState sourceState(
            FunnelRun run,
            OntologyMapping mapping,
            ObjectRecord record,
            FunnelCandidate candidate,
            int priority,
            String conflictPolicy,
            LocalDateTime now
    ) {
        ObjectSourceState state = new ObjectSourceState();
        state.setId(UUID.randomUUID());
        state.setProjectId(run.getProjectId());
        state.setObjectRecordId(record.getId());
        state.setMappingId(run.getMappingId());
        state.setSourcePrimaryKey(candidate.getPrimaryKey());
        state.setPropertiesJson(candidate.getPropertiesJson());
        state.setSourceVersion(run.getDatasetVersionId());
        state.setSourceRunId(run.getId());
        state.setSourcePriority(priority);
        state.setConflictPolicy(conflictPolicy);
        state.setLastSeenAt(now);
        state.setCreatedAt(now);
        state.setUpdatedAt(now);
        return state;
    }

    private ObjectSearchOutboxEvent searchEvent(ObjectRecord record, String operation, LocalDateTime now) {
        ObjectSearchOutboxEvent event = new ObjectSearchOutboxEvent();
        event.setId(UUID.randomUUID());
        event.setProjectId(record.getProjectId());
        event.setObjectRecordId(record.getId());
        event.setObjectVersion(record.getObjectVersion());
        event.setOperation(operation);
        event.setAttemptCount(0);
        event.setNextRetryAt(now);
        event.setCreatedAt(now);
        event.setUpdatedAt(now);
        return event;
    }

    private SegmentCounters handleMissingRows(FunnelRun run, OntologyMapping mapping) {
        DatasetBatchMode batchMode = runtimeMapper.findDatasetVersion(run.getProjectId(), run.getDatasetVersionId())
                .map(version -> version.getBatchMode() == null ? DatasetBatchMode.FULL_SNAPSHOT : version.getBatchMode())
                .orElse(DatasetBatchMode.FULL_SNAPSHOT);
        if (batchMode != DatasetBatchMode.FULL_SNAPSHOT
                || !"DELETE_CONTRIBUTION".equals(mapping.getMissingRowPolicy())) {
            return new SegmentCounters(0, 0, 0, 0);
        }
        long updated = 0;
        long deleted = 0;
        long unchanged = 0;
        LocalDateTime now = LocalDateTime.now();
        for (UUID objectId : runtimeMapper.findMissingContributionObjectIds(
                run.getProjectId(), run.getMappingId(), run.getId()
        )) {
            ObjectRecord missing = runtimeMapper.findObjectForUpdateById(run.getProjectId(), objectId).orElse(null);
            if (missing == null) {
                continue;
            }
            runtimeMapper.deleteObjectPropertyContributions(objectId, run.getMappingId());
            runtimeMapper.deleteObjectSourceState(objectId, run.getMappingId());
            MaterializationResult result = materialize(run, missing, now);
            enqueueSearch(missing, result == MaterializationResult.DELETED ? "DELETE" : "UPSERT", result, now);
            if (result == MaterializationResult.UNCHANGED) unchanged++;
            else if (result == MaterializationResult.DELETED) deleted++;
            else updated++;
        }
        return new SegmentCounters(0, updated, deleted, unchanged);
    }

    public static UUID stableEventId(UUID datasetVersionId, String primaryKey, String contentHash) {
        return UUID.nameUUIDFromBytes(
                (datasetVersionId + ":" + primaryKey + ":" + contentHash).getBytes(StandardCharsets.UTF_8)
        );
    }

    private void replaceContribution(
            FunnelRun run,
            OntologyMapping mapping,
            ObjectRecord record,
            FunnelCandidate candidate,
            LocalDateTime now
    ) {
        int priority = mapping.getSourcePriority();
        String conflictPolicy = mapping.getConflictPolicy() == null ? "PRIORITY" : mapping.getConflictPolicy();
        ObjectSourceState state = new ObjectSourceState();
        state.setId(UUID.randomUUID());
        state.setProjectId(run.getProjectId());
        state.setObjectRecordId(record.getId());
        state.setMappingId(run.getMappingId());
        state.setSourcePrimaryKey(candidate.getPrimaryKey());
        state.setPropertiesJson(candidate.getPropertiesJson());
        state.setSourceVersion(run.getDatasetVersionId());
        state.setSourceRunId(run.getId());
        state.setSourcePriority(priority);
        state.setConflictPolicy(conflictPolicy);
        state.setLastSeenAt(now);
        state.setCreatedAt(now);
        state.setUpdatedAt(now);
        runtimeMapper.upsertObjectSourceState(state);

        runtimeMapper.deleteObjectPropertyContributions(record.getId(), run.getMappingId());
        JsonNode properties = readJson(candidate.getPropertiesJson());
        properties.fields().forEachRemaining(entry -> {
            ObjectPropertyContribution contribution = new ObjectPropertyContribution();
            contribution.setId(UUID.randomUUID());
            contribution.setProjectId(run.getProjectId());
            contribution.setObjectRecordId(record.getId());
            contribution.setMappingId(run.getMappingId());
            contribution.setPropertyCode(entry.getKey());
            contribution.setValueJson(entry.getValue().toString());
            contribution.setSourceVersion(run.getDatasetVersionId());
            contribution.setSourceRunId(run.getId());
            contribution.setSourcePriority(priority);
            contribution.setConflictPolicy(conflictPolicy);
            contribution.setWinner(false);
            contribution.setCreatedAt(now);
            contribution.setUpdatedAt(now);
            runtimeMapper.insertObjectPropertyContribution(contribution);
        });
    }

    private MaterializationResult materialize(FunnelRun run, ObjectRecord record, LocalDateTime now) {
        List<ObjectPropertyContribution> contributions = runtimeMapper.findObjectPropertyContributions(record.getId());
        if (runtimeMapper.countObjectSourceStates(record.getId()) == 0) {
            if (record.getDeletedAt() != null) {
                return MaterializationResult.UNCHANGED;
            }
            String before = record.getEffectiveProperties();
            // M4: keep ACTIVE action edits visible even when every data contribution is gone
            List<com.mgdaas.whartonto.action.model.ObjectPropertyEdit> remainingEdits =
                    actionMapper.findActiveObjectPropertyEdits(record.getProjectId(), record.getId());
            ActionEditOverlayService.MergeResult deletedOverlay =
                    actionOverlayService.merge("{}", remainingEdits);
            record.setOntologyVersionId(run.getOntologyVersionId());
            record.setBaseProperties("{}");
            record.setEffectiveProperties(deletedOverlay.effectiveJson());
            record.setContentHash(deletedOverlay.contentHash());
            record.setObjectVersion(record.getObjectVersion() + 1);
            record.setSourceVersion(run.getDatasetVersionId());
            record.setDeletedAt(now);
            record.setUpdatedAt(now);
            requireOne(runtimeMapper.updateObjectRecord(record));
            runtimeMapper.insertObjectChangeLog(change(
                    run, record, record.getPrimaryKey(), record.getContentHash(), before, null, "DELETED", now
            ));
            return MaterializationResult.DELETED;
        }

        runtimeMapper.clearObjectPropertyWinners(record.getId());
        Map<String, List<ObjectPropertyContribution>> byProperty = new LinkedHashMap<>();
        for (ObjectPropertyContribution contribution : contributions) {
            byProperty.computeIfAbsent(contribution.getPropertyCode(), ignored -> new ArrayList<>()).add(contribution);
        }
        ObjectNode effective = objectMapper.createObjectNode();
        for (Map.Entry<String, List<ObjectPropertyContribution>> entry : byProperty.entrySet()) {
            List<ObjectPropertyContribution> choices = entry.getValue();
            int highest = choices.getFirst().getSourcePriority();
            List<ObjectPropertyContribution> top = choices.stream()
                    .filter(choice -> choice.getSourcePriority() == highest)
                    .toList();
            long distinctValues = top.stream().map(ObjectPropertyContribution::getValueJson).distinct().count();
            if (distinctValues > 1 && top.stream().anyMatch(choice -> "REJECT".equals(choice.getConflictPolicy()))) {
                throw new AppException(
                        "FUNNEL_PROPERTY_CONFLICT",
                        "Conflicting highest-priority contributions for property " + entry.getKey()
                );
            }
            ObjectPropertyContribution winner = top.getFirst();
            runtimeMapper.markObjectPropertyWinner(winner.getId());
            effective.set(entry.getKey(), readJson(winner.getValueJson()));
        }
        String propertiesJson = writeJson(effective);
        // M4: re-apply ACTIVE action edits so hydration never loses overlay modifications
        List<com.mgdaas.whartonto.action.model.ObjectPropertyEdit> activeEdits =
                actionMapper.findActiveObjectPropertyEdits(record.getProjectId(), record.getId());
        ActionEditOverlayService.MergeResult overlaid =
                actionOverlayService.merge(propertiesJson, activeEdits);
        String contentHash = overlaid.contentHash();
        // compare base semantically (JsonNode equality is key-order insensitive) because
        // PostgreSQL JSONB normalizes stored documents and byte-level hashes would always differ
        boolean baseChanged = !semanticEquals(propertiesJson, record.getBaseProperties());
        boolean effectiveChanged = !contentHash.equals(record.getContentHash());
        if (!baseChanged && !effectiveChanged && record.getDeletedAt() == null) {
            record.setOntologyVersionId(run.getOntologyVersionId());
            record.setSourceVersion(run.getDatasetVersionId());
            record.setUpdatedAt(now);
            requireOne(runtimeMapper.refreshObjectObservation(record));
            return MaterializationResult.UNCHANGED;
        }
        String before = record.getEffectiveProperties();
        record.setOntologyVersionId(run.getOntologyVersionId());
        record.setBaseProperties(propertiesJson);
        record.setEffectiveProperties(overlaid.effectiveJson());
        record.setContentHash(contentHash);
        record.setObjectVersion(record.getObjectVersion() + 1);
        record.setSourceVersion(run.getDatasetVersionId());
        record.setDeletedAt(null);
        record.setUpdatedAt(now);
        requireOne(runtimeMapper.updateObjectRecord(record));
        runtimeMapper.insertObjectChangeLog(change(
                run, record, record.getPrimaryKey(), contentHash, before, overlaid.effectiveJson(), "UPDATED", now
        ));
        // M4 FK maintenance: ACTIVE edits may hold foreign-key values — re-sync links
        // so hydration keeps action-established relationships intact
        if (!activeEdits.isEmpty()) {
            actionFkLinkSync.run(run.getId(), record, overlaid.effectiveJson(), now);
        }
        return MaterializationResult.UPDATED;
    }

    private boolean semanticEquals(String left, String right) {
        if (left == null && right == null) return true;
        try {
            JsonNode leftNode = objectMapper.readTree(left == null ? "{}" : left);
            JsonNode rightNode = objectMapper.readTree(right == null ? "{}" : right);
            return leftNode.equals(rightNode);
        } catch (Exception exception) {
            return false;
        }
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (Exception exception) {
            throw new AppException("FUNNEL_VALUE_INVALID", "Stored contribution JSON is invalid");
        }
    }

    private String writeJson(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new AppException("FUNNEL_VALUE_INVALID", "Effective properties cannot be serialized");
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private ObjectRecord createRecord(FunnelRun run, FunnelCandidate candidate, LocalDateTime now) {
        ObjectRecord record = new ObjectRecord();
        record.setId(UUID.randomUUID());
        record.setProjectId(run.getProjectId());
        record.setObjectTypeId(run.getObjectTypeId());
        record.setOntologyVersionId(run.getOntologyVersionId());
        record.setPrimaryKey(candidate.getPrimaryKey());
        record.setBaseProperties(candidate.getPropertiesJson());
        record.setEffectiveProperties(candidate.getPropertiesJson());
        record.setContentHash(candidate.getContentHash());
        record.setObjectVersion(1);
        record.setSourceVersion(run.getDatasetVersionId());
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        return record;
    }

    private ObjectChangeLog change(
            FunnelRun run,
            ObjectRecord record,
            FunnelCandidate candidate,
            String before,
            String changeType,
            LocalDateTime now
    ) {
        return change(
                run,
                record,
                candidate.getPrimaryKey(),
                candidate.getContentHash(),
                before,
                candidate.getPropertiesJson(),
                changeType,
                now
        );
    }

    private ObjectChangeLog change(
            FunnelRun run,
            ObjectRecord record,
            String primaryKey,
            String contentHash,
            String before,
            String after,
            String changeType,
            LocalDateTime now
    ) {
        ObjectChangeLog change = new ObjectChangeLog();
        change.setId(UUID.randomUUID());
        String eventHash = "DELETED".equals(changeType) ? contentHash + ":DELETED" : contentHash;
        change.setEventId(stableEventId(run.getDatasetVersionId(), primaryKey, eventHash));
        change.setSourceRunId(run.getId());
        change.setObjectRecordId(record.getId());
        change.setObjectVersion(record.getObjectVersion());
        change.setChangeType(changeType);
        change.setBeforeJson(before);
        change.setAfterJson(after);
        change.setSource("FUNNEL");
        change.setCreatedAt(now);
        return change;
    }

    private enum MaterializationResult {
        UPDATED,
        DELETED,
        UNCHANGED
    }

    private void enqueueSearch(ObjectRecord record, String operation, MaterializationResult result, LocalDateTime now) {
        if (result == MaterializationResult.UNCHANGED) {
            return;
        }
        ObjectSearchOutboxEvent event = new ObjectSearchOutboxEvent();
        event.setId(UUID.randomUUID());
        event.setProjectId(record.getProjectId());
        event.setObjectRecordId(record.getId());
        event.setObjectVersion(record.getObjectVersion());
        event.setOperation(operation);
        event.setAttemptCount(0);
        event.setNextRetryAt(now);
        event.setCreatedAt(now);
        event.setUpdatedAt(now);
        runtimeMapper.insertObjectSearchOutbox(event);
    }

    private void requireOne(int updated) {
        if (updated != 1) {
            throw new AppException("FUNNEL_PUBLISH_CONFLICT", "Object changed during Funnel publication");
        }
    }

    public record PublicationResult(
            long readCount,
            long createdCount,
            long updatedCount,
            long deletedCount,
            long unchangedCount,
            long linkCreatedCount,
            long linkDeletedCount,
            long linkPendingCount
    ) {
    }
}
