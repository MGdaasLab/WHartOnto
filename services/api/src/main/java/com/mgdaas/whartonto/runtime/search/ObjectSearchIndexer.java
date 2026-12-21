package com.mgdaas.whartonto.runtime.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class ObjectSearchIndexer {
    private static final Logger LOGGER = LoggerFactory.getLogger(ObjectSearchIndexer.class);
    private final RuntimeMapper runtimeMapper;
    private final ObjectSearchGateway gateway;
    private final ObjectSearchProperties properties;
    private final ObjectMapper objectMapper;
    private boolean initialized;

    public ObjectSearchIndexer(RuntimeMapper runtimeMapper, ObjectSearchGateway gateway,
                               ObjectSearchProperties properties, ObjectMapper objectMapper) {
        this.runtimeMapper = runtimeMapper;
        this.gateway = gateway;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "#{@objectSearchPollIntervalMillis}")
    @Transactional
    public void poll() {
        if (!properties.isEnabled()) {
            return;
        }
        List<ObjectSearchOutboxEvent> events = runtimeMapper.findDueObjectSearchOutbox(
                LocalDateTime.now(), Math.min(200, Math.max(1, properties.getBatchSize()))
        );
        if (events.isEmpty()) {
            return;
        }
        try {
            if (!initialized && gateway instanceof OpenSearchObjectSearchGateway openSearch) {
                openSearch.ensureIndex();
                initialized = true;
            }
            Map<UUID, ObjectSearchOutboxEvent> latest = new LinkedHashMap<>();
            events.stream().sorted(Comparator.comparingLong(ObjectSearchOutboxEvent::getObjectVersion))
                    .forEach(event -> latest.put(event.getObjectRecordId(), event));
            Map<UUID, ObjectRecord> records = loadRecords(latest.values());
            List<ObjectSearchDocument> upserts = new ArrayList<>();
            List<UUID> deletes = new ArrayList<>();
            for (ObjectSearchOutboxEvent event : latest.values()) {
                ObjectRecord record = records.get(event.getObjectRecordId());
                if (record == null || "DELETE".equals(event.getOperation())) {
                    deletes.add(event.getObjectRecordId());
                } else {
                    JsonNode values = read(record.getEffectiveProperties());
                    upserts.add(new ObjectSearchDocument(
                            record.getProjectId(), record.getObjectTypeId(), record.getId(), record.getPrimaryKey(),
                            values, flatten(values), record.getObjectVersion(), record.getUpdatedAt()
                    ));
                }
            }
            gateway.bulk(upserts, deletes);
            runtimeMapper.markObjectSearchOutboxProcessed(events.stream().map(ObjectSearchOutboxEvent::getId).toList(), LocalDateTime.now());
        } catch (RuntimeException exception) {
            int attempt = events.stream().mapToInt(ObjectSearchOutboxEvent::getAttemptCount).max().orElse(0) + 1;
            long seconds = Math.min(3600, 1L << Math.min(12, attempt));
            String error = sanitize(exception.getMessage());
            LocalDateTime now = LocalDateTime.now();
            runtimeMapper.rescheduleObjectSearchOutbox(
                    events.stream().map(ObjectSearchOutboxEvent::getId).toList(), attempt,
                    now.plusSeconds(seconds), error, now
            );
            LOGGER.warn("Object search indexing batch failed: {}", error);
        }
    }

    private Map<UUID, ObjectRecord> loadRecords(Iterable<ObjectSearchOutboxEvent> events) {
        Map<UUID, List<UUID>> idsByProject = new LinkedHashMap<>();
        for (ObjectSearchOutboxEvent event : events) {
            idsByProject.computeIfAbsent(event.getProjectId(), ignored -> new ArrayList<>()).add(event.getObjectRecordId());
        }
        Map<UUID, ObjectRecord> records = new LinkedHashMap<>();
        idsByProject.forEach((projectId, ids) -> runtimeMapper.findObjectsByIds(projectId, ids)
                .forEach(record -> records.put(record.getId(), record)));
        return records;
    }

    private JsonNode read(String json) {
        try {
            return objectMapper.readTree(json == null ? "{}" : json);
        } catch (Exception exception) {
            throw new ObjectSearchException("Stored object properties are invalid", exception);
        }
    }

    private String flatten(JsonNode node) {
        StringBuilder value = new StringBuilder();
        node.fields().forEachRemaining(entry -> {
            if (entry.getValue().isValueNode()) {
                value.append(entry.getValue().asText()).append(' ');
            }
        });
        return value.toString().trim();
    }

    private String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return "OpenSearch request failed";
        }
        String sanitized = value.replaceAll("https?://[^\\s]+", "[endpoint]");
        return sanitized.substring(0, Math.min(512, sanitized.length()));
    }
}
