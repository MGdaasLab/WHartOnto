package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.event.AgentEventBus;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AgentEventBus:per-run Sinks 总线——appendEvent 落库后发布,SSE 端点订阅推送。
 * 语义:订阅时带 afterSequence 先回放缓冲中序号更大的事件,再实时接收;
 * run 终态后 complete;无订阅者的发布静默丢弃(SSE 是轮询的增强,不是唯一通道)。
 */
class AgentEventBusTests {
    private final AgentEventBus bus = new AgentEventBus();
    private final List<UUID> runs = new CopyOnWriteArrayList<>();

    @AfterEach
    void completeAll() {
        runs.forEach(bus::complete);
    }

    private AgentRunEvent event(UUID runId, long sequence, String type) {
        return new AgentRunEvent(UUID.randomUUID(), runId,
                UUID.fromString("10000000-0000-0000-0000-000000000001"), sequence, type, "{}", null);
    }

    @Test
    void subscriberReceivesEventsPublishedAfterSubscription() {
        UUID runId = UUID.randomUUID();
        runs.add(runId);
        List<AgentRunEvent> received = new CopyOnWriteArrayList<>();
        bus.subscribe(runId, 0).subscribe(received::add);

        bus.publish(event(runId, 1, "run_started"));
        bus.publish(event(runId, 2, "assistant_delta"));

        assertThat(received).extracting(AgentRunEvent::sequenceNumber).containsExactly(1L, 2L);
    }

    @Test
    void subscriptionWithAfterSequenceSkipsOlderEvents() {
        UUID runId = UUID.randomUUID();
        runs.add(runId);
        bus.publish(event(runId, 1, "run_started"));

        List<AgentRunEvent> received = new CopyOnWriteArrayList<>();
        bus.subscribe(runId, 1).subscribe(received::add);
        bus.publish(event(runId, 2, "assistant_delta"));
        bus.publish(event(runId, 3, "run_status_changed"));

        assertThat(received).extracting(AgentRunEvent::sequenceNumber).containsExactly(2L, 3L);
    }

    @Test
    void publishWithoutSubscriberIsSilentlyDropped() {
        UUID runId = UUID.randomUUID();
        runs.add(runId);
        // 不订阅直接发布:不得抛异常(SSE 断开期间的事件靠轮询补)
        bus.publish(event(runId, 1, "run_started"));
    }

    @Test
    void completingRunTerminatesSubscriberFlux() {
        UUID runId = UUID.randomUUID();
        runs.remove(runId);
        List<Boolean> completions = new CopyOnWriteArrayList<>();
        bus.subscribe(runId, 0).subscribe(ignored -> { }, ignored -> { }, () -> completions.add(true));

        bus.publish(event(runId, 1, "run_status_changed"));
        bus.complete(runId);

        assertThat(completions).containsExactly(true);
    }

    @Test
    void subscribingAfterCompletionYieldsImmediateCompletion() {
        UUID runId = UUID.randomUUID();
        bus.complete(runId);

        List<Object> signals = new CopyOnWriteArrayList<>();
        bus.subscribe(runId, 0).collectList()
                .timeout(Duration.ofSeconds(2))
                .subscribe(list -> signals.add("done:" + list.size()), error -> signals.add(error));

        // 完成后的订阅:空列表立即返回(collectList 空 onNext = 流已终结)
        assertThat(signals).containsExactly("done:0");
    }
}
