package com.mgdaas.whartonto.authz.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthzOutboxService {
    public static final String PROJECT_AUTHORIZATION = "PROJECT_AUTHORIZATION";

    private final AuthzOutboxMapper mapper;
    private final ObjectMapper objectMapper;

    public AuthzOutboxService(AuthzOutboxMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    public AuthzOutboxEvent append(String aggregateType, UUID aggregateId, String eventType, Map<String, ?> payload) {
        mapper.lockAggregate(aggregateType, aggregateId);
        LocalDateTime now = LocalDateTime.now();
        AuthzOutboxEvent event = new AuthzOutboxEvent(
                UUID.randomUUID(),
                aggregateType,
                aggregateId,
                mapper.nextSequence(aggregateType, aggregateId),
                eventType,
                serialize(payload),
                "PENDING",
                0,
                now,
                now
        );
        mapper.insert(event);
        return event;
    }

    private String serialize(Map<String, ?> payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Authorization outbox payload is not serializable", exception);
        }
    }
}
