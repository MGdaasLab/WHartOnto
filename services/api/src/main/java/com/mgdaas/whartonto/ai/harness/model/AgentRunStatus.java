package com.mgdaas.whartonto.ai.harness.model;

import java.util.Map;
import java.util.Set;

public enum AgentRunStatus {
    CREATED,
    RUNNING,
    WAITING_APPROVAL,
    WAITING_INPUT,
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMED_OUT;

    private static final Map<AgentRunStatus, Set<AgentRunStatus>> TRANSITIONS = Map.of(
            CREATED, Set.of(RUNNING, CANCELLED),
            RUNNING, Set.of(WAITING_APPROVAL, WAITING_INPUT, COMPLETED, FAILED, CANCELLED, TIMED_OUT),
            WAITING_APPROVAL, Set.of(RUNNING, CANCELLED),
            WAITING_INPUT, Set.of(RUNNING, CANCELLED),
            COMPLETED, Set.of(),
            FAILED, Set.of(),
            CANCELLED, Set.of(),
            TIMED_OUT, Set.of()
    );

    public boolean canTransitionTo(AgentRunStatus target) {
        return TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
