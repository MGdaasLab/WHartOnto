package com.mgdaas.whartonto.runtime;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.mgdaas.whartonto.runtime.config.FunnelWorkerProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.service.FunnelCandidateBuilder;
import com.mgdaas.whartonto.runtime.service.FunnelDataException;
import com.mgdaas.whartonto.runtime.service.FunnelJobStateService;
import com.mgdaas.whartonto.runtime.service.FunnelMetrics;
import com.mgdaas.whartonto.runtime.service.FunnelPreflight;
import com.mgdaas.whartonto.runtime.service.FunnelPreflightService;
import com.mgdaas.whartonto.runtime.service.FunnelWorker;
import com.mgdaas.whartonto.runtime.service.ObjectPublisher;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FunnelWorkerTests {
    @Test
    void rejectsUnsafeWorkerConfigurationAtStartup() {
        FunnelWorkerProperties properties = new FunnelWorkerProperties();
        properties.setBatchSize(0);

        assertThatThrownBy(() -> new FunnelWorker(
                mock(RuntimeMapper.class),
                mock(FunnelJobStateService.class),
                mock(FunnelPreflightService.class),
                mock(FunnelCandidateBuilder.class),
                mock(ObjectPublisher.class),
                properties,
                mock(FunnelMetrics.class)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch size");
    }

    @Test
    void conditionallyClaimsAndCompletesPendingRuns() {
        Fixture fixture = new Fixture();
        when(fixture.mapper.findPendingFunnelRunIds(3)).thenReturn(List.of(fixture.run.getId()));
        when(fixture.state.claim(fixture.run.getId())).thenReturn(Optional.of(fixture.run));
        FunnelPreflight preflight = mock(FunnelPreflight.class);
        when(fixture.preflight.validateHydrating(
                fixture.run.getProjectId(), fixture.run.getDatasetVersionId(), fixture.run.getMappingId(), fixture.run.getOntologyVersionId()
        )).thenReturn(preflight);
        when(fixture.builder.materialize(
                eq(fixture.run.getId()), eq(preflight), any(Runnable.class), eq(fixture.properties.getHeartbeatInterval())
        )).thenReturn(2L);

        fixture.worker.poll();

        verify(fixture.builder).materialize(
                eq(fixture.run.getId()), eq(preflight), any(Runnable.class), eq(fixture.properties.getHeartbeatInterval())
        );
        verify(fixture.publisher).publish(fixture.run.getId());
        verify(fixture.state, never()).fail(any(), any(), any());
    }

    @Test
    void recordsStableFailureAndContinuesWhenSourceReadFails() {
        Fixture fixture = new Fixture();
        when(fixture.mapper.findPendingFunnelRunIds(3)).thenReturn(List.of(fixture.run.getId()));
        when(fixture.state.claim(fixture.run.getId())).thenReturn(Optional.of(fixture.run));
        FunnelPreflight preflight = mock(FunnelPreflight.class);
        when(fixture.preflight.validateHydrating(any(), any(), any(), any())).thenReturn(preflight);
        when(fixture.builder.materialize(
                eq(fixture.run.getId()), eq(preflight), any(Runnable.class), eq(fixture.properties.getHeartbeatInterval())
        ))
                .thenThrow(new FunnelDataException("FUNNEL_STAGING_READ_FAILED", "password=secret", 0));

        fixture.worker.poll();

        verify(fixture.state).fail(eq(fixture.run), eq("FUNNEL_STAGING_READ_FAILED"), eq("Staging dataset could not be read"));
        verify(fixture.publisher, never()).publish(any());
    }

    @Test
    void doesNotAttachCredentialBearingExceptionsToFailureLogs() {
        Fixture fixture = new Fixture();
        when(fixture.mapper.findPendingFunnelRunIds(3)).thenReturn(List.of(fixture.run.getId()));
        when(fixture.state.claim(fixture.run.getId())).thenReturn(Optional.of(fixture.run));
        FunnelPreflight preflight = mock(FunnelPreflight.class);
        when(fixture.preflight.validateHydrating(any(), any(), any(), any())).thenReturn(preflight);
        when(fixture.builder.materialize(
                eq(fixture.run.getId()), eq(preflight), any(Runnable.class), eq(fixture.properties.getHeartbeatInterval())
        )).thenThrow(new FunnelDataException("FUNNEL_STAGING_READ_FAILED", "password=secret", 0));
        ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(FunnelWorker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            fixture.worker.poll();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getFormattedMessage()).doesNotContain("secret", "password=");
        assertThat(appender.list.getFirst().getThrowableProxy()).isNull();
    }

    @Test
    void recoversStaleRunsBeforePolling() {
        Fixture fixture = new Fixture();
        when(fixture.mapper.findPendingFunnelRunIds(3)).thenReturn(List.of());

        fixture.worker.poll();

        verify(fixture.state).recoverStale(any(LocalDateTime.class));
    }

    private static final class Fixture {
        private final RuntimeMapper mapper = mock(RuntimeMapper.class);
        private final FunnelJobStateService state = mock(FunnelJobStateService.class);
        private final FunnelPreflightService preflight = mock(FunnelPreflightService.class);
        private final FunnelCandidateBuilder builder = mock(FunnelCandidateBuilder.class);
        private final ObjectPublisher publisher = mock(ObjectPublisher.class);
        private final FunnelMetrics metrics = mock(FunnelMetrics.class);
        private final FunnelRun run = run();
        private final FunnelWorkerProperties properties = new FunnelWorkerProperties();
        private final FunnelWorker worker;

        private Fixture() {
            properties.setBatchSize(3);
            properties.setStaleRunTimeout(Duration.ofMinutes(10));
            worker = new FunnelWorker(mapper, state, preflight, builder, publisher, properties, metrics);
        }

        private static FunnelRun run() {
            FunnelRun run = new FunnelRun();
            run.setId(UUID.randomUUID());
            run.setProjectId(UUID.randomUUID());
            run.setDatasetVersionId(UUID.randomUUID());
            run.setMappingId(UUID.randomUUID());
            run.setOntologyVersionId(UUID.randomUUID());
            return run;
        }
    }
}
