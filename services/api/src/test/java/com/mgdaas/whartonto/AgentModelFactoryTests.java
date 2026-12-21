package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.AgentModelFactory;
import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentModelFactoryTests {
    private final AgentModelFactory factory = new AgentModelFactory();

    @Test
    void cachesModelInstancePerConfigKey() {
        ResolvedModelGatewayConfig config = config("k1");

        assertThat(factory.create(config)).isSameAs(factory.create(config));
    }

    @Test
    void differentCredentialsProduceDifferentInstances() {
        assertThat(factory.create(config("k1"))).isNotSameAs(factory.create(config("k2")));
    }

    @Test
    void optionalKeyProviderBuildsWithoutApiKey() {
        ResolvedModelGatewayConfig config = new ResolvedModelGatewayConfig(
                true, UUID.randomUUID(), UUID.randomUUID(), "ollama",
                "http://127.0.0.1:11434/v1", "  ", "llama3", 60, true);

        assertThat(factory.create(config)).isNotNull();
    }

    private ResolvedModelGatewayConfig config(String apiKey) {
        return new ResolvedModelGatewayConfig(
                true,
                UUID.fromString("00000000-0000-0000-0000-0000000000aa"),
                UUID.fromString("00000000-0000-0000-0000-0000000000bb"),
                "deepseek",
                "https://models.example.test/v1",
                apiKey,
                "deepseek-chat",
                60,
                true
        );
    }
}
