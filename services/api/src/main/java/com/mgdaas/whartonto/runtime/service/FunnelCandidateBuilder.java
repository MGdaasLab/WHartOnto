package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelCandidate;
import com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class FunnelCandidateBuilder {
    private static final int MATERIALIZE_FLUSH = 500;

    private final ObjectMapper objectMapper;
    private final FunnelValueConverter converter;
    private final StagingRowReader rowReader;
    private final RuntimeMapper runtimeMapper;
    private final RuntimeBatchWriter batchWriter;

    public FunnelCandidateBuilder(
            ObjectMapper objectMapper,
            FunnelValueConverter converter,
            StagingRowReader rowReader,
            RuntimeMapper runtimeMapper,
            RuntimeBatchWriter batchWriter
    ) {
        this.objectMapper = objectMapper;
        this.converter = converter;
        this.rowReader = rowReader;
        this.runtimeMapper = runtimeMapper;
        this.batchWriter = batchWriter;
    }

    public long materialize(UUID funnelRunId, FunnelPreflight preflight) {
        return materialize(funnelRunId, preflight, () -> {}, Duration.ofDays(1));
    }

    public long materialize(
            UUID funnelRunId,
            FunnelPreflight preflight,
            Runnable heartbeat,
            Duration heartbeatInterval
    ) {
        runtimeMapper.deleteFunnelCandidates(funnelRunId);
        runtimeMapper.deleteFunnelLinkCandidates(funnelRunId);
        AtomicLong count = new AtomicLong();
        AtomicLong nextHeartbeat = new AtomicLong(System.nanoTime());
        // Buffered batch writes (WHONTO-113 follow-up): row-by-row mapper inserts were
        // the materialization bottleneck (~1 round trip per candidate + per link).
        // Rows are buffered and flushed through the batch writer every MATERIALIZE_FLUSH
        // rows; duplicate primary keys surface on flush with the offending row number.
        List<FunnelCandidate> pendingCandidates = new ArrayList<>(MATERIALIZE_FLUSH);
        List<FunnelLinkCandidate> pendingLinks = new ArrayList<>();
        Set<String> seenPrimaryKeys = new java.util.HashSet<>();
        // Link candidate folding: identical (mapping, source, target) triples collapse
        // to one row, matching the previous row-by-row insert-if-absent behaviour.
        Set<String> seenLinkKeys = new java.util.HashSet<>();
        rowReader.read(preflight, row -> {
            long now = System.nanoTime();
            if (now >= nextHeartbeat.get()) {
                heartbeat.run();
                nextHeartbeat.set(now + Math.max(1, heartbeatInterval.toNanos()));
            }
            FunnelCandidate candidate = candidate(funnelRunId, preflight, row);
            if (!seenPrimaryKeys.add(candidate.getPrimaryKey())) {
                throw new FunnelDataException(
                        "FUNNEL_DUPLICATE_PRIMARY_KEY",
                        "Duplicate normalized primary key " + candidate.getPrimaryKey(),
                        row.rowNumber()
                );
            }
            pendingCandidates.add(candidate);
            if ("UPSERT".equals(candidate.getOperation())) {
                materializeLinks(funnelRunId, preflight, row, candidate.getPrimaryKey(), pendingLinks, seenLinkKeys);
            }
            if (pendingCandidates.size() >= MATERIALIZE_FLUSH) {
                flush(pendingCandidates, pendingLinks);
            }
            count.incrementAndGet();
        });
        flush(pendingCandidates, pendingLinks);
        heartbeat.run();
        long materialized = count.get();
        Long reported = preflight.datasetVersion() == null
                ? null
                : preflight.datasetVersion().getReportedRowCount();
        if (reported != null && reported != materialized) {
            throw new FunnelDataException(
                    "FUNNEL_ROW_COUNT_MISMATCH",
                    "Materialized row count does not match the committed dataset version",
                    0
            );
        }
        return materialized;
    }

    private void flush(List<FunnelCandidate> candidates, List<FunnelLinkCandidate> links) {
        if (candidates.isEmpty()) {
            return;
        }
        // Defensive copies: the buffers are cleared right after the writes, and the
        // writer (or its callers/verifiers) may still hold the passed references.
        List<FunnelCandidate> candidateBatch = List.copyOf(candidates);
        List<FunnelLinkCandidate> linkBatch = List.copyOf(links);
        try {
            batchWriter.insertFunnelCandidates(candidateBatch);
        } catch (DuplicateKeyException exception) {
            // The in-memory guard catches duplicates within one run; this handles the
            // (impossible-after-delete) cross-run case and any driver-level surfacing.
            throw new FunnelDataException(
                    "FUNNEL_DUPLICATE_PRIMARY_KEY",
                    "Duplicate normalized primary key during flush",
                    candidateBatch.getLast().getSourceRowNumber(),
                    exception
            );
        }
        if (!linkBatch.isEmpty()) {
            batchWriter.insertFunnelLinkCandidates(linkBatch);
        }
        candidates.clear();
        links.clear();
    }

    private void materializeLinks(
            UUID funnelRunId,
            FunnelPreflight preflight,
            StagingRowReader.StagingRow row,
            String objectPrimaryKey,
            List<FunnelLinkCandidate> buffer,
            Set<String> seenLinkKeys
    ) {
        for (int index = 0; index < preflight.linkMappings().size(); index++) {
            OntologyLinkMapping linkMapping = preflight.linkMappings().get(index);
            String sourceCode = preflight.linkSourceFields().get(index).getCode();
            Object rawReference = row.values().get(sourceCode);
            if (rawReference == null || rawReference.toString().isBlank()) {
                continue;
            }
            String referencedPrimaryKey = converter.identityReference(rawReference, row.rowNumber());
            FunnelLinkCandidate candidate = new FunnelLinkCandidate();
            candidate.setId(UUID.randomUUID());
            candidate.setFunnelRunId(funnelRunId);
            candidate.setLinkMappingId(linkMapping.getId());
            if ("OUTGOING".equals(linkMapping.getDirection())) {
                candidate.setSourcePrimaryKey(objectPrimaryKey);
                candidate.setTargetPrimaryKey(referencedPrimaryKey);
            } else if ("INCOMING".equals(linkMapping.getDirection())) {
                candidate.setSourcePrimaryKey(referencedPrimaryKey);
                candidate.setTargetPrimaryKey(objectPrimaryKey);
            } else {
                throw new FunnelDataException(
                        "FUNNEL_MAPPING_NOT_READY",
                        "Unsupported link mapping direction",
                        row.rowNumber()
                );
            }
            candidate.setSourceRowNumber(row.rowNumber());
            candidate.setCreatedAt(LocalDateTime.now());
            String linkKey = linkMapping.getId() + "|" + candidate.getSourcePrimaryKey()
                    + "|" + candidate.getTargetPrimaryKey();
            if (seenLinkKeys.add(linkKey)) {
                buffer.add(candidate);
            }
        }
    }

    private FunnelCandidate candidate(UUID funnelRunId, FunnelPreflight preflight, StagingRowReader.StagingRow row) {
        TreeMap<String, Object> properties = new TreeMap<>();
        String primaryKey = null;
        String operation = operation(preflight, row);
        for (int index = 0; index < preflight.mappingFields().size(); index++) {
            OntologyMappingField mappingField = preflight.mappingFields().get(index);
            String sourceCode = preflight.sourceFields().get(index).getCode();
            OntologyProperty target = preflight.targetProperties().get(index);
            Object rawValue = row.values().get(sourceCode);
            if ("DELETE".equals(operation) && !"PRIMARY_KEY".equals(mappingField.getFieldRole())) {
                continue;
            }
            Object value = converter.required(
                    target.getCode(),
                    target.getDataType(),
                    rawValue,
                    row.rowNumber(),
                    target.isRequired() || "PRIMARY_KEY".equals(mappingField.getFieldRole())
            );
            if ("PRIMARY_KEY".equals(mappingField.getFieldRole())) {
                primaryKey = converter.identity(rawValue, row.rowNumber());
                value = primaryKey;
            }
            if (!"DELETE".equals(operation)) {
                properties.put(target.getCode(), value);
            }
        }
        if (primaryKey == null) {
            throw new FunnelDataException("FUNNEL_PRIMARY_KEY_INVALID", "Primary key mapping is missing", row.rowNumber());
        }
        String propertiesJson = write(properties, row.rowNumber());
        FunnelCandidate candidate = new FunnelCandidate(
                UUID.randomUUID(),
                funnelRunId,
                primaryKey,
                propertiesJson,
                sha256(propertiesJson),
                row.rowNumber(),
                LocalDateTime.now()
        );
        candidate.setOperation(operation);
        return candidate;
    }

    private String operation(FunnelPreflight preflight, StagingRowReader.StagingRow row) {
        if (preflight.datasetVersion() == null
                || preflight.datasetVersion().getBatchMode()
                != com.mgdaas.whartonto.runtime.model.DatasetBatchMode.UPSERT_DELTA) {
            return "UPSERT";
        }
        if (preflight.operationField() == null) {
            throw new FunnelDataException(
                    "FUNNEL_OPERATION_FIELD_MISSING", "Delta mapping operation field is missing", row.rowNumber()
            );
        }
        Object raw = row.values().get(preflight.operationField().getCode());
        String normalized = raw == null ? "" : raw.toString().trim().toUpperCase(java.util.Locale.ROOT);
        if (!"UPSERT".equals(normalized) && !"DELETE".equals(normalized)) {
            throw new FunnelDataException(
                    "FUNNEL_OPERATION_INVALID", "Delta operation must be UPSERT or DELETE", row.rowNumber()
            );
        }
        return normalized;
    }

    private String write(TreeMap<String, Object> properties, long rowNumber) {
        try {
            return objectMapper.writeValueAsString(properties);
        } catch (JsonProcessingException exception) {
            throw new FunnelDataException("FUNNEL_VALUE_INVALID", "Candidate properties cannot be serialized", rowNumber, exception);
        }
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
