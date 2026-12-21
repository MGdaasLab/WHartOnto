package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.runtime.config.FunnelWorkerProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.service.DatasetVersionService;
import com.mgdaas.whartonto.runtime.service.FunnelJobStateService;
import com.mgdaas.whartonto.runtime.service.FunnelMetrics;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FunnelJobStateServiceTests {
    @Test
    void heartbeatFailsFastAfterLeaseOwnershipIsLost() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        FunnelJobStateService service = new FunnelJobStateService(
                mapper,
                mock(DatasetVersionService.class),
                new FunnelWorkerProperties(),
                mock(AuditEventService.class),
                mock(FunnelMetrics.class)
        );
        UUID runId = UUID.randomUUID();
        when(mapper.heartbeatFunnelRun(eq(runId), any())).thenReturn(0);

        assertThatThrownBy(() -> service.heartbeat(runId))
                .hasMessageContaining("lease");
    }

    @Test
    void staleRecoveryRechecksCutoffBeforeReleasingDatasetVersion() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        DatasetVersionService versions = mock(DatasetVersionService.class);
        FunnelWorkerProperties properties = new FunnelWorkerProperties();
        FunnelJobStateService service = new FunnelJobStateService(
                mapper, versions, properties, mock(AuditEventService.class), mock(FunnelMetrics.class)
        );
        FunnelRun run = run();
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(30);
        when(mapper.findStaleRunningRunIds(cutoff, properties.getBatchSize())).thenReturn(List.of(run.getId()));
        when(mapper.findFunnelRunForUpdate(run.getId())).thenReturn(Optional.of(run));
        when(mapper.failStaleFunnelRun(eq(run.getId()), eq(cutoff), any(), any(), any())).thenReturn(0);

        service.recoverStale(cutoff);

        verify(versions, never()).returnToCommitted(any(), any(), any(), any());
    }

    @Test
    void staleRecoveryReleasesVersionOnlyAfterConditionalFailureWins() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        DatasetVersionService versions = mock(DatasetVersionService.class);
        FunnelWorkerProperties properties = new FunnelWorkerProperties();
        FunnelJobStateService service = new FunnelJobStateService(
                mapper, versions, properties, mock(AuditEventService.class), mock(FunnelMetrics.class)
        );
        FunnelRun run = run();
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(30);
        when(mapper.findStaleRunningRunIds(cutoff, properties.getBatchSize())).thenReturn(List.of(run.getId()));
        when(mapper.findFunnelRunForUpdate(run.getId())).thenReturn(Optional.of(run));
        when(mapper.failStaleFunnelRun(eq(run.getId()), eq(cutoff), any(), any(), any())).thenReturn(1);

        service.recoverStale(cutoff);

        verify(versions).returnToCommitted(eq(run.getProjectId()), eq(run.getDatasetVersionId()), any(), any());
    }

    private FunnelRun run() {
        FunnelRun run = new FunnelRun();
        run.setId(UUID.randomUUID());
        run.setProjectId(UUID.randomUUID());
        run.setDatasetVersionId(UUID.randomUUID());
        return run;
    }
}
