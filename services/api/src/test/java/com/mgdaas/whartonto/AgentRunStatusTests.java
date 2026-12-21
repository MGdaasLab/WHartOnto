package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.model.AgentRunStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRunStatusTests {

    @Test
    void allowsSpecLifecycleTransitions() {
        assertThat(AgentRunStatus.CREATED.canTransitionTo(AgentRunStatus.RUNNING)).isTrue();
        assertThat(AgentRunStatus.RUNNING.canTransitionTo(AgentRunStatus.WAITING_APPROVAL)).isTrue();
        assertThat(AgentRunStatus.RUNNING.canTransitionTo(AgentRunStatus.WAITING_INPUT)).isTrue();
        assertThat(AgentRunStatus.WAITING_APPROVAL.canTransitionTo(AgentRunStatus.RUNNING)).isTrue();
        assertThat(AgentRunStatus.WAITING_INPUT.canTransitionTo(AgentRunStatus.RUNNING)).isTrue();
        assertThat(AgentRunStatus.RUNNING.canTransitionTo(AgentRunStatus.COMPLETED)).isTrue();
        assertThat(AgentRunStatus.RUNNING.canTransitionTo(AgentRunStatus.FAILED)).isTrue();
        assertThat(AgentRunStatus.RUNNING.canTransitionTo(AgentRunStatus.TIMED_OUT)).isTrue();
        assertThat(AgentRunStatus.WAITING_APPROVAL.canTransitionTo(AgentRunStatus.CANCELLED)).isTrue();
        assertThat(AgentRunStatus.WAITING_INPUT.canTransitionTo(AgentRunStatus.CANCELLED)).isTrue();
    }

    @Test
    void rejectsIllegalTransitions() {
        assertThat(AgentRunStatus.COMPLETED.canTransitionTo(AgentRunStatus.RUNNING)).isFalse();
        assertThat(AgentRunStatus.CREATED.canTransitionTo(AgentRunStatus.COMPLETED)).isFalse();
        assertThat(AgentRunStatus.CANCELLED.canTransitionTo(AgentRunStatus.RUNNING)).isFalse();
        assertThat(AgentRunStatus.FAILED.canTransitionTo(AgentRunStatus.WAITING_APPROVAL)).isFalse();
        assertThat(AgentRunStatus.CREATED.canTransitionTo(AgentRunStatus.CREATED)).isFalse();
    }

    @Test
    void terminalStatesHaveNoOutgoingEdges() {
        for (AgentRunStatus terminal : new AgentRunStatus[]{AgentRunStatus.COMPLETED, AgentRunStatus.FAILED,
                AgentRunStatus.CANCELLED, AgentRunStatus.TIMED_OUT}) {
            for (AgentRunStatus target : AgentRunStatus.values()) {
                assertThat(terminal.canTransitionTo(target)).isFalse();
            }
        }
    }
}
