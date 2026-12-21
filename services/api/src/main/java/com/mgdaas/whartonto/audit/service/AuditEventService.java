package com.mgdaas.whartonto.audit.service;

import com.mgdaas.whartonto.audit.mapper.AuditEventMapper;
import com.mgdaas.whartonto.audit.model.AuditEvent;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AuditEventService {
    private final AuditEventMapper auditEventMapper;

    public AuditEventService(AuditEventMapper auditEventMapper) {
        this.auditEventMapper = auditEventMapper;
    }

    public void record(UUID projectId, UUID actorId, String eventType, String resourceType, String resourceId, String payloadJson) {
        auditEventMapper.insertAuditEvent(new AuditEvent(
                UUID.randomUUID(),
                projectId,
                actorId,
                eventType,
                resourceType,
                resourceId,
                payloadJson == null ? "{}" : payloadJson,
                LocalDateTime.now()
        ));
    }

    public List<AuditEvent> listProjectEvents(UUID projectId, int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, 200));
        return auditEventMapper.findAuditEvents(projectId, boundedLimit);
    }
}