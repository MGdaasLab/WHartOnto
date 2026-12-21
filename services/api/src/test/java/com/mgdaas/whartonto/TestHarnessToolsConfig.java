package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import com.mgdaas.whartonto.ai.harness.tool.HarnessTool;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 测试工具集（test.echo / test.write）：以 @TestConfiguration 提供给需要真实 HarnessTool bean 的测试类
 * （AgentRunServiceTests、ToolGatewayTests）经 @Import 共享，不会注册到主应用上下文。
 */
@TestConfiguration
public class TestHarnessToolsConfig {

    @Bean
    public HarnessTool echoTool() {
        return new HarnessTool() {
            @Override
            public String name() {
                return "test.echo";
            }

            @Override
            public ToolRisk risk() {
                return ToolRisk.READ;
            }

            @Override
            public String execute(com.mgdaas.whartonto.ai.harness.model.AgentRun run,
                                  com.fasterxml.jackson.databind.JsonNode args, CurrentUser principal) {
                assertThat(com.mgdaas.whartonto.identity.security.CurrentUserContext.requireUserId())
                        .isEqualTo(principal.id());
                return "{\"echo\":true}";
            }
        };
    }

    @Bean
    public HarnessTool writeTool() {
        return new HarnessTool() {
            @Override
            public String name() {
                return "test.write";
            }

            @Override
            public ToolRisk risk() {
                return ToolRisk.WRITE;
            }

            @Override
            public String execute(com.mgdaas.whartonto.ai.harness.model.AgentRun run,
                                  com.fasterxml.jackson.databind.JsonNode args, CurrentUser principal) {
                return "{\"written\":true}";
            }
        };
    }
}
