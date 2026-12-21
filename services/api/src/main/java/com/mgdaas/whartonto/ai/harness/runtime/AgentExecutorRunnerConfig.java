package com.mgdaas.whartonto.ai.harness.runtime;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.support.TaskExecutorAdapter;

import java.util.concurrent.Executors;

/**
 * 统一 run 执行器的异步线程池：create 返回后在 afterCommit 提交执行，
 * 避免占用请求线程跑长 ReAct 循环。虚线程（Loom）适配 IO 密集的模型往返等待。
 */
@Configuration
public class AgentExecutorRunnerConfig {

    @Bean(name = "agentExecutorRunner")
    public TaskExecutor agentExecutorRunner() {
        return new TaskExecutorAdapter(Executors.newVirtualThreadPerTaskExecutor());
    }
}
