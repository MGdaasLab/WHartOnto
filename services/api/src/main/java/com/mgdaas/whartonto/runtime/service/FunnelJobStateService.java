package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.runtime.config.FunnelWorkerProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class FunnelJobStateService {
    private final RuntimeMapper runtimeMapper;
    private final DatasetVersionService datasetVersionService;
    private final FunnelWorkerProperties properties;
    private final AuditEventService auditEventService;
    private final FunnelMetrics metrics;

    public FunnelJobStateService(
            RuntimeMapper runtimeMapper,
            DatasetVersionService datasetVersionService,
            FunnelWorkerProperties properties,
            AuditEventService auditEventService,
            FunnelMetrics metrics
    ) {
        this.runtimeMapper = runtimeMapper;
        this.datasetVersionService = datasetVersionService;
        this.properties = properties;
        this.auditEventService = auditEventService;
        this.metrics = metrics;
    }

    @Transactional
    public Optional<FunnelRun> claim(UUID runId) {
        LocalDateTime now = LocalDateTime.now();
        if (runtimeMapper.claimFunnelRun(runId, now) != 1) {
            return Optional.empty();
        }
        return runtimeMapper.findFunnelRunForUpdate(runId);
    }

    @Transactional
    public void heartbeat(UUID runId) {
        if (runtimeMapper.heartbeatFunnelRun(runId, LocalDateTime.now()) != 1) {
            throw new AppException("FUNNEL_RUN_LEASE_LOST", "Funnel run lease is no longer owned");
        }
    }

    @Transactional
    public void fail(FunnelRun run, String errorCode, String errorSummary) {
        LocalDateTime now = LocalDateTime.now();
        if (runtimeMapper.failFunnelRun(run.getId(), errorCode, errorSummary, now) == 1) {
            datasetVersionService.returnToCommitted(run.getProjectId(), run.getDatasetVersionId(), errorSummary, now);
            auditFailure(run, errorCode);
        }
    }

    @Transactional
    public void recoverStale(LocalDateTime cutoff) {
        for (UUID runId : runtimeMapper.findStaleRunningRunIds(cutoff, properties.getBatchSize())) {
            runtimeMapper.findFunnelRunForUpdate(runId).ifPresent(run ->
                    failStaleWithinTransaction(run, cutoff, LocalDateTime.now())
            );
        }
    }

    private void failStaleWithinTransaction(FunnelRun run, LocalDateTime cutoff, LocalDateTime now) {
        String summary = "Funnel execution was interrupted";
        if (runtimeMapper.failStaleFunnelRun(run.getId(), cutoff, "FUNNEL_RUN_STALE", summary, now) == 1) {
            datasetVersionService.returnToCommitted(run.getProjectId(), run.getDatasetVersionId(), summary, now);
            auditFailure(run, "FUNNEL_RUN_STALE");
            metrics.recordStaleRecovery();
        }
    }

    private void auditFailure(FunnelRun run, String errorCode) {
        auditEventService.record(
                run.getProjectId(),
                run.getCreatedBy(),
                "FUNNEL_RUN_FAILED",
                "FUNNEL_RUN",
                run.getId().toString(),
                "{\"datasetVersionId\":\"%s\",\"errorCode\":\"%s\"}".formatted(
                        run.getDatasetVersionId(), json(errorCode)
                )
        );
    }

    private String json(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
