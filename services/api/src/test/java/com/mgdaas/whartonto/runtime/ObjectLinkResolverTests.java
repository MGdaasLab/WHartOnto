package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.runtime.config.ObjectLinkResolverProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.UnresolvedObjectLink;
import com.mgdaas.whartonto.runtime.service.FunnelMetrics;
import com.mgdaas.whartonto.runtime.service.ObjectLinkResolver;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectLinkResolverTests {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 28, 13, 0);
    private static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);

    @Test
    void resolvesDueIntentWhenBothEndpointsExist() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        FunnelMetrics metrics = mock(FunnelMetrics.class);
        ObjectLinkResolverProperties properties = properties();
        ObjectLinkResolver resolver = new ObjectLinkResolver(mapper, properties, metrics, CLOCK);
        UnresolvedObjectLink pending = pending();
        when(mapper.findDueUnresolvedObjectLinks(any(LocalDateTime.class), any(Integer.class)))
                .thenReturn(List.of(pending));
        when(mapper.lockOntologyLinkMapping(pending.getProjectId(), pending.getLinkMappingId()))
                .thenReturn(pending.getLinkMappingId());
        when(mapper.claimUnresolvedObjectLink(pending.getId(), pending.getUpdatedAt(), NOW)).thenReturn(1);
        when(mapper.findObject(pending.getProjectId(), pending.getSourceObjectTypeId(), pending.getSourcePrimaryKey()))
                .thenReturn(Optional.of(object()));
        when(mapper.findObject(pending.getProjectId(), pending.getTargetObjectTypeId(), pending.getTargetPrimaryKey()))
                .thenReturn(Optional.of(object()));
        when(mapper.insertObjectLinkIfAbsent(any())).thenReturn(1);

        resolver.poll();

        var order = inOrder(mapper);
        order.verify(mapper).lockOntologyLinkMapping(pending.getProjectId(), pending.getLinkMappingId());
        order.verify(mapper).claimUnresolvedObjectLink(pending.getId(), pending.getUpdatedAt(), NOW);
        verify(mapper).resolveUnresolvedObjectLink(any(), any(LocalDateTime.class));
        verify(mapper).insertObjectLinkChangeLog(any());
        verify(metrics).recordLinkResolution("resolved");
    }

    @Test
    void reschedulesMissingEndpointWithBoundedExponentialDelay() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        FunnelMetrics metrics = mock(FunnelMetrics.class);
        ObjectLinkResolverProperties properties = properties();
        ObjectLinkResolver resolver = new ObjectLinkResolver(mapper, properties, metrics, CLOCK);
        UnresolvedObjectLink pending = pending();
        pending.setAttemptCount(4);
        when(mapper.findDueUnresolvedObjectLinks(any(LocalDateTime.class), any(Integer.class)))
                .thenReturn(List.of(pending));
        when(mapper.lockOntologyLinkMapping(pending.getProjectId(), pending.getLinkMappingId()))
                .thenReturn(pending.getLinkMappingId());
        when(mapper.claimUnresolvedObjectLink(pending.getId(), pending.getUpdatedAt(), NOW)).thenReturn(1);
        when(mapper.findObject(any(), any(), any())).thenReturn(Optional.empty());

        resolver.poll();

        verify(mapper).rescheduleUnresolvedObjectLink(
                pending.getId(), 5, "Endpoint object is not available", NOW.plus(properties.getMaxDelay()), NOW
        );
        verify(metrics).recordLinkResolution("deferred");
    }

    private ObjectLinkResolverProperties properties() {
        ObjectLinkResolverProperties properties = new ObjectLinkResolverProperties();
        properties.setBatchSize(10);
        properties.setInitialDelay(Duration.ofMinutes(1));
        properties.setMaxDelay(Duration.ofMinutes(5));
        return properties;
    }

    private UnresolvedObjectLink pending() {
        UnresolvedObjectLink link = new UnresolvedObjectLink();
        link.setId(UUID.randomUUID());
        link.setProjectId(UUID.randomUUID());
        link.setLinkMappingId(UUID.randomUUID());
        link.setLinkTypeId(UUID.randomUUID());
        link.setSourceObjectTypeId(UUID.randomUUID());
        link.setSourcePrimaryKey("source");
        link.setTargetObjectTypeId(UUID.randomUUID());
        link.setTargetPrimaryKey("target");
        link.setSourceVersion(UUID.randomUUID());
        link.setSourceRunId(UUID.randomUUID());
        link.setUpdatedAt(LocalDateTime.of(2026, 7, 28, 12, 0));
        return link;
    }

    private ObjectRecord object() {
        ObjectRecord object = new ObjectRecord();
        object.setId(UUID.randomUUID());
        return object;
    }
}
