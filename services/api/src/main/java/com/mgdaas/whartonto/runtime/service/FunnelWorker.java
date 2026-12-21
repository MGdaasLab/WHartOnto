package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.runtime.config.FunnelWorkerProperties;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.Duration;

@Service
public class FunnelWorker {
    private static final Logger log = LoggerFactory.getLogger(FunnelWorker.class);

    private final RuntimeMapper runtimeMapper;
    private final FunnelJobStateService stateService;
    private final FunnelPreflightService preflightService;
    private final FunnelCandidateBuilder candidateBuilder;
    private final ObjectPublisher objectPublisher;
    private final FunnelWorkerProperties properties;
    private final FunnelMetrics metrics;

    public FunnelWorker(
            RuntimeMapper runtimeMapper,
            FunnelJobStateService stateService,
            FunnelPreflightService preflightService,
            FunnelCandidateBuilder candidateBuilder,
            ObjectPublisher objectPublisher,
            FunnelWorkerProperties properties,
            FunnelMetrics metrics
    ) {
        this.runtimeMapper = runtimeMapper;
        this.stateService = stateService;
        this.preflightService = preflightService;
        this.candidateBuilder = candidateBuilder;
        this.objectPublisher = objectPublisher;
        this.properties = properties;
        this.metrics = metrics;
        requirePositiveBounded("poll interval", properties.getPollInterval(), Duration.ofHours(1));
        requirePositiveBounded("query timeout", properties.getQueryTimeout(), Duration.ofHours(24));
        requirePositiveBounded("heartbeat interval", properties.getHeartbeatInterval(), Duration.ofDays(7));
        requirePositiveBounded("stale timeout", properties.getStaleRunTimeout(), Duration.ofDays(7));
        if (properties.getBatchSize() < 1 || properties.getBatchSize() > 1000) {
            throw new IllegalArgumentException("Funnel batch size must be from 1 through 1000");
        }
        if (properties.getHeartbeatInterval().compareTo(properties.getStaleRunTimeout()) >= 0) {
            throw new IllegalArgumentException("Funnel heartbeat interval must be positive and shorter than stale timeout");
        }
        if (properties.getQueryTimeout().compareTo(properties.getStaleRunTimeout()) >= 0) {
            throw new IllegalArgumentException("Funnel query timeout must be shorter than stale timeout");
        }
    }

    private void requirePositiveBounded(String name, Duration value, Duration maximum) {
        if (value == null || value.isZero() || value.isNegative() || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException("Funnel " + name + " must be positive and no greater than " + maximum);
        }
    }

    public void poll() {
        stateService.recoverStale(LocalDateTime.now().minus(properties.getStaleRunTimeout()));
        for (var runId : runtimeMapper.findPendingFunnelRunIds(properties.getBatchSize())) {
            stateService.claim(runId).ifPresent(this::execute);
        }
    }

    private void execute(FunnelRun run) {
        long started = System.nanoTime();
        if (run.getCreatedAt() != null) {
            metrics.recordQueueDelay(Duration.between(run.getCreatedAt(), LocalDateTime.now()));
        }
        try {
            FunnelPreflight preflight = preflightService.validateHydrating(
                    run.getProjectId(),
                    run.getDatasetVersionId(),
                    run.getMappingId(),
                    run.getOntologyVersionId()
            );
            long materializationStarted = System.nanoTime();
            try {
                candidateBuilder.materialize(
                        run.getId(),
                        preflight,
                        () -> stateService.heartbeat(run.getId()),
                        properties.getHeartbeatInterval()
                );
            } finally {
                metrics.recordPhase("materialization", Duration.ofNanos(System.nanoTime() - materializationStarted));
            }
            long publicationStarted = System.nanoTime();
            ObjectPublisher.PublicationResult result;
            try {
                result = objectPublisher.publish(run.getId());
            } finally {
                metrics.recordPhase("publication", Duration.ofNanos(System.nanoTime() - publicationStarted));
            }
            metrics.recordRun("succeeded", "none", Duration.ofNanos(System.nanoTime() - started), result);
        } catch (RuntimeException exception) {
            String errorCode = errorCode(exception);
            log.error(
                    "Funnel run {} failed with {} ({})",
                    run.getId(),
                    errorCode,
                    exception.getClass().getSimpleName()
            );
            stateService.fail(run, errorCode, safeSummary(exception));
            metrics.recordRun("failed", errorCode, Duration.ofNanos(System.nanoTime() - started), null);
        }
    }

    private String safeSummary(RuntimeException exception) {
        if (!(exception instanceof FunnelDataException dataException)) {
            return "Funnel execution failed";
        }
        return switch (dataException.getErrorCode()) {
            case "FUNNEL_DUPLICATE_PRIMARY_KEY" -> withRow("Duplicate primary key", dataException.getRowNumber());
            case "FUNNEL_STAGING_READ_FAILED" -> "Staging dataset could not be read";
            default -> sanitize(dataException.getMessage());
        };
    }

    private String withRow(String message, long rowNumber) {
        return rowNumber > 0 ? message + " at row " + rowNumber : message;
    }

    private String sanitize(String message) {
        if (message == null || message.isBlank()) {
            return "Funnel execution failed";
        }
        String sanitized = message
                .replaceAll("(?i)(password|passwd|token|secret|credential)=\\S+", "$1=[REDACTED]")
                .replaceAll("[\\r\\n\\t]", " ");
        return sanitized.substring(0, Math.min(sanitized.length(), 512));
    }

    private String errorCode(RuntimeException exception) {
        if (exception instanceof FunnelDataException dataException) {
            return dataException.getErrorCode();
        }
        if (exception instanceof AppException appException) {
            return appException.getErrorCode();
        }
        return "FUNNEL_EXECUTION_FAILED";
    }
}
