package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AgentRunMapperTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Autowired
    private AgentRunMapper mapper;

    @Test
    void runLifecycleWithOptimisticStatusGuard() {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");

        assertThat(mapper.updateRunStatus(runId, PROJECT_ID, "RUNNING", "WAITING_APPROVAL", null, null)).isEqualTo(1);
        // 已变为 WAITING_APPROVAL，再用 RUNNING 为期望值必然冲突
        assertThat(mapper.updateRunStatus(runId, PROJECT_ID, "RUNNING", "COMPLETED", null, null)).isZero();
        assertThat(mapper.findRun(runId, PROJECT_ID).status()).isEqualTo("WAITING_APPROVAL");

        AgentRun otherProjectRun = insertRun(UUID.randomUUID(), "RUNNING");
        assertThat(mapper.findRun(otherProjectRun.id(), UUID.randomUUID())).isNull();
    }

    @Test
    void eventSequenceIsMonotonicPerRun() {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "COMPLETED");

        long first = mapper.nextEventSequence(runId);
        mapper.insertEvent(event(runId, first, "run_started"));
        long second = mapper.nextEventSequence(runId);
        mapper.insertEvent(event(runId, second, "tool_result"));

        assertThat(first).isEqualTo(1L);
        assertThat(second).isEqualTo(2L);
        assertThat(mapper.findEvents(runId, PROJECT_ID, 0)).extracting(AgentRunEvent::sequenceNumber)
                .containsExactly(1L, 2L);
        assertThat(mapper.findEvents(runId, PROJECT_ID, 1)).extracting(AgentRunEvent::sequenceNumber)
                .containsExactly(2L);
    }

    @Test
    void invocationClaimIsAtomicAgainstDuplicateProcessing() {
        UUID runId = UUID.randomUUID();
        insertRun(runId, "RUNNING");
        UUID invocationId = UUID.randomUUID();
        mapper.insertInvocation(invocation(runId, invocationId, "PENDING_APPROVAL"));

        assertThat(mapper.claimInvocation(invocationId, "PENDING_APPROVAL", "APPROVED", null)).isEqualTo(1);
        // 第二次认领同一 invocation 必须失败——重复批准不能重复执行
        assertThat(mapper.claimInvocation(invocationId, "PENDING_APPROVAL", "APPROVED", null)).isZero();
        mapper.updateInvocationResult(invocationId, "SUCCEEDED", "{\"ok\":true}", null);
        assertThat(mapper.findInvocation(invocationId, PROJECT_ID).status()).isEqualTo("SUCCEEDED");
    }

    private AgentRun insertRun(UUID runId, String status) {
        AgentRun run = new AgentRun(
                runId, PROJECT_ID, null, "modeling", "ontology-modeling", "PROJECT", "CONFIRMATION",
                status, "USER", UUID.fromString("00000000-0000-0000-0000-000000000001"),
                null, null, null, 0, null, null, null, null, null);
        mapper.insertRun(run);
        return run;
    }

    private AgentRunEvent event(UUID runId, long sequence, String type) {
        return new AgentRunEvent(UUID.randomUUID(), runId, PROJECT_ID, sequence, type, "{}", null);
    }

    private AgentInvocation invocation(UUID runId, UUID id, String status) {
        return new AgentInvocation(id, runId, PROJECT_ID, "objects.query", "{}",
                hashOf("{}"), "READ", "CONFIRMATION", "REQUIRE_APPROVAL", status,
                null, null, null, null, null, null, null, null);
    }

    private String hashOf(String value) {
        return org.springframework.util.DigestUtils.md5DigestAsHex(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
