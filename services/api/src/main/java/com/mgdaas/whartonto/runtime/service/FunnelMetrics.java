package com.mgdaas.whartonto.runtime.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;

@Component
public class FunnelMetrics {
    private static final Set<String> PHASES = Set.of("materialization", "publication");
    private static final Set<String> ERROR_CODES = Set.of(
            "none",
            "FUNNEL_STAGING_READ_FAILED",
            "FUNNEL_VALUE_INVALID",
            "FUNNEL_DUPLICATE_PRIMARY_KEY",
            "FUNNEL_ROW_COUNT_MISMATCH",
            "FUNNEL_RUN_LEASE_LOST",
            "FUNNEL_RUN_STALE",
            "FUNNEL_EXECUTION_FAILED"
    );
    private final MeterRegistry registry;

    public FunnelMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordRequested() {
        Counter.builder("whartonto.funnel.runs.requested")
                .register(registry)
                .increment();
    }

    public void recordRun(
            String outcome,
            String errorCode,
            Duration duration,
            ObjectPublisher.PublicationResult result
    ) {
        Counter.builder("whartonto.funnel.runs")
                .tag("outcome", outcome)
                .tag("error_code", boundedErrorCode(errorCode))
                .register(registry)
                .increment();
        Timer.builder("whartonto.funnel.run.duration")
                .tag("outcome", outcome)
                .register(registry)
                .record(duration);
        if (result != null) {
            rows("read", result.readCount());
            rows("created", result.createdCount());
            rows("updated", result.updatedCount());
            rows("deleted", result.deletedCount());
            rows("unchanged", result.unchangedCount());
            links("created", result.linkCreatedCount());
            links("deleted", result.linkDeletedCount());
            links("pending", result.linkPendingCount());
        }
    }

    public void recordLinkResolution(String outcome) {
        Counter.builder("whartonto.funnel.link.resolution")
                .tag("outcome", Set.of("resolved", "deferred").contains(outcome) ? outcome : "other")
                .register(registry)
                .increment();
    }

    public void recordStaleRecovery() {
        Counter.builder("whartonto.funnel.stale.recoveries")
                .register(registry)
                .increment();
        Counter.builder("whartonto.funnel.runs")
                .tag("outcome", "failed")
                .tag("error_code", "FUNNEL_RUN_STALE")
                .register(registry)
                .increment();
    }

    public void recordQueueDelay(Duration duration) {
        Timer.builder("whartonto.funnel.queue.delay")
                .register(registry)
                .record(duration.isNegative() ? Duration.ZERO : duration);
    }

    public void recordPhase(String phase, Duration duration) {
        Timer.builder("whartonto.funnel.phase.duration")
                .tag("phase", PHASES.contains(phase) ? phase : "other")
                .register(registry)
                .record(duration);
    }

    private void rows(String result, long count) {
        Counter.builder("whartonto.funnel.rows")
                .tag("result", result)
                .register(registry)
                .increment(count);
    }

    private void links(String result, long count) {
        Counter.builder("whartonto.funnel.links")
                .tag("result", result)
                .register(registry)
                .increment(count);
    }

    private String boundedErrorCode(String errorCode) {
        return errorCode != null && ERROR_CODES.contains(errorCode) ? errorCode : "other";
    }
}
