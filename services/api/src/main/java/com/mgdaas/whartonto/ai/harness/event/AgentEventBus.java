package com.mgdaas.whartonto.ai.harness.event;

import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-run 内存事件总线:事件落库(ai_agent_event)成功后发布到此,SSE 端点订阅推送。
 *
 * <p>语义:
 * <ul>
 *   <li>{@link #publish}——写入单 run 的 sink;无订阅者时静默丢弃(SSE 是轮询的增强而非唯一通道,
 *       断线期间的事件由前端回退轮询 afterSequence 补齐)。</li>
 *   <li>{@link #subscribe}——订阅前先回放缓冲中 sequence &gt; afterSequence 的历史(迟到订阅者
 *       不断流),再接收实时发布;过滤在流上做,Sinks 本体不裁剪。</li>
 *   <li>{@link #complete}——run 终态时终结该 run 的流;完成后再订阅得到空流立即 complete。</li>
 * </ul>
 *
 * <p>实现备注:使用 {@code Sinks.many().replay().limit(N)} 保留最近若干事件供迟到订阅回放,
 * N 取 256——覆盖一轮长回复的 delta 量级;更早的缺口由订阅方以轮询兜底,不追求总线全量回放。
 */
@Component
public class AgentEventBus {

    private static final int REPLAY_BUFFER = 256;

    private final Map<UUID, Sinks.Many<AgentRunEvent>> sinks = new ConcurrentHashMap<>();
    /** 已 complete 的 run:再订阅得到空流立即完成,不得静默新建 sink(否则订阅挂死)。 */
    private final Set<UUID> completed = ConcurrentHashMap.newKeySet();

    public void publish(AgentRunEvent event) {
        Sinks.Many<AgentRunEvent> sink = sinks.get(event.runId());
        if (sink != null) {
            sink.tryEmitNext(event);
        }
    }

    public Flux<AgentRunEvent> subscribe(UUID runId, long afterSequence) {
        if (completed.contains(runId)) {
            return Flux.empty();
        }
        Sinks.Many<AgentRunEvent> sink = sinks.computeIfAbsent(runId, ignored -> create());
        return sink.asFlux().filter(event -> event.sequenceNumber() > afterSequence);
    }

    /** run 终态后调用:终结流并移除注册(完成后的再订阅得到空流)。 */
    public void complete(UUID runId) {
        completed.add(runId);
        Sinks.Many<AgentRunEvent> sink = sinks.remove(runId);
        if (sink != null) {
            sink.tryEmitComplete();
        }
    }

    private Sinks.Many<AgentRunEvent> create() {
        return Sinks.many().replay().limit(REPLAY_BUFFER);
    }
}
