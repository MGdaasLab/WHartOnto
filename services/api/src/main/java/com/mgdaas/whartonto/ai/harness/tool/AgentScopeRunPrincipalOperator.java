package com.mgdaas.whartonto.ai.harness.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.policy.DefaultToolExecutionPolicy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentScopeRunPrincipalOperator {

    @Bean
    public PrincipalOperator principalOperator() {
        return PrincipalOperator.threadLocal();
    }

    // 主应用当前尚无 HarnessTool 实现（Task 6 引入）；经 ObjectProvider 聚合，
    // 零工具时网关仍可启动，行为等价于构造注入 List<HarnessTool>。
    @Bean
    public ToolGateway toolGateway(
            ObjectProvider<HarnessTool> tools,
            AgentRunMapper mapper,
            DefaultToolExecutionPolicy policy,
            PrincipalOperator principalOperator,
            PrincipalResolver principalResolver,
            ObjectMapper objectMapper,
            com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus
    ) {
        return new ToolGateway(tools.orderedStream().toList(), mapper, policy, principalOperator, principalResolver,
                objectMapper, eventBus);
    }
}
