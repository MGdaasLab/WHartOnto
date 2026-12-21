package com.mgdaas.whartonto.ai.harness.runtime;

import java.util.UUID;

/**
 * 统一 run 的执行驱动：消费 run 的首条 user_input 事件 → 组装提示与工具 → ReAct 循环 →
 * 事件回写 → 终态收口。实现必须自带异常兜底（异常转 run FAILED），调用方无需捕获。
 */
public interface AgentExecutor {

    void execute(UUID projectId, UUID runId);
}
