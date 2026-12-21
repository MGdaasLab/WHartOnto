package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.runtime.config.ObjectLinkResolverProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectLink;
import com.mgdaas.whartonto.runtime.model.ObjectLinkChangeLog;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class ObjectLinkResolver {
    private final RuntimeMapper runtimeMapper;
    private final ObjectLinkResolverProperties properties;
    private final FunnelMetrics metrics;
    private final Clock clock;

    @Autowired
    public ObjectLinkResolver(
            RuntimeMapper runtimeMapper,
            ObjectLinkResolverProperties properties,
            FunnelMetrics metrics
    ) {
        this(runtimeMapper, properties, metrics, Clock.systemDefaultZone());
    }

    public ObjectLinkResolver(
            RuntimeMapper runtimeMapper,
            ObjectLinkResolverProperties properties,
            FunnelMetrics metrics,
            Clock clock
    ) {
        this.runtimeMapper = runtimeMapper;
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional
    public void poll() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (UnresolvedObjectLink pending : runtimeMapper.findDueUnresolvedObjectLinks(now, properties.getBatchSize())) {
            if (runtimeMapper.lockOntologyLinkMapping(pending.getProjectId(), pending.getLinkMappingId()) == null) {
                continue;
            }
            if (runtimeMapper.claimUnresolvedObjectLink(pending.getId(), pending.getUpdatedAt(), now) != 1) {
                continue;
            }
            resolve(pending, now);
        }
    }

    private void resolve(UnresolvedObjectLink pending, LocalDateTime claimedAt) {
        ObjectRecord source = runtimeMapper.findObject(
                pending.getProjectId(), pending.getSourceObjectTypeId(), pending.getSourcePrimaryKey()
        ).orElse(null);
        ObjectRecord target = runtimeMapper.findObject(
                pending.getProjectId(), pending.getTargetObjectTypeId(), pending.getTargetPrimaryKey()
        ).orElse(null);
        if (source == null || target == null) {
            int attempt = pending.getAttemptCount() + 1;
            Duration delay = boundedDelay(attempt);
            runtimeMapper.rescheduleUnresolvedObjectLink(
                    pending.getId(),
                    attempt,
                    "Endpoint object is not available",
                    claimedAt.plus(delay),
                    claimedAt
            );
            metrics.recordLinkResolution("deferred");
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        ObjectLink link = new ObjectLink();
        link.setId(UUID.randomUUID());
        link.setProjectId(pending.getProjectId());
        link.setLinkTypeId(pending.getLinkTypeId());
        link.setSourceObjectId(source.getId());
        link.setTargetObjectId(target.getId());
        link.setLinkMappingId(pending.getLinkMappingId());
        link.setSourceVersion(pending.getSourceVersion());
        link.setCreatedAt(now);
        link.setUpdatedAt(now);
        if (runtimeMapper.insertObjectLinkIfAbsent(link) == 1) {
            runtimeMapper.insertObjectLinkChangeLog(createdChange(pending, link, now));
        }
        runtimeMapper.resolveUnresolvedObjectLink(pending.getId(), now);
        metrics.recordLinkResolution("resolved");
    }

    private ObjectLinkChangeLog createdChange(UnresolvedObjectLink pending, ObjectLink link, LocalDateTime now) {
        ObjectLinkChangeLog change = new ObjectLinkChangeLog();
        change.setId(UUID.randomUUID());
        change.setEventId(UUID.nameUUIDFromBytes((pending.getSourceRunId() + ":" + link.getLinkTypeId()
                + ":" + link.getSourceObjectId() + ":" + link.getTargetObjectId() + ":CREATED")
                .getBytes(StandardCharsets.UTF_8)));
        change.setSourceRunId(pending.getSourceRunId());
        change.setObjectLinkId(link.getId());
        change.setLinkTypeId(link.getLinkTypeId());
        change.setSourceObjectId(link.getSourceObjectId());
        change.setTargetObjectId(link.getTargetObjectId());
        change.setChangeType("CREATED");
        change.setCreatedAt(now);
        return change;
    }

    private Duration boundedDelay(int attempt) {
        long multiplier = 1L << Math.min(30, Math.max(0, attempt - 1));
        Duration delay;
        try {
            delay = properties.getInitialDelay().multipliedBy(multiplier);
        } catch (ArithmeticException exception) {
            delay = properties.getMaxDelay();
        }
        return delay.compareTo(properties.getMaxDelay()) > 0 ? properties.getMaxDelay() : delay;
    }
}
