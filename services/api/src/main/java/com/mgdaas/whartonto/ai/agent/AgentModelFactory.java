package com.mgdaas.whartonto.ai.agent;

import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import io.agentscope.core.model.Model;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AgentModelFactory {
    private static final String PLACEHOLDER_API_KEY = "not-required";

    private final Map<String, Model> cache = new ConcurrentHashMap<>();

    public Model create(ResolvedModelGatewayConfig config) {
        return create(config, false);
    }

    public Model create(ResolvedModelGatewayConfig config, boolean stream) {
        return cache.computeIfAbsent(cacheKey(config, stream), ignored -> build(config, stream));
    }

    private Model build(ResolvedModelGatewayConfig config, boolean stream) {
        if (hasText(config.apiKey())) {
            return OpenAIChatModel.builder()
                    .baseUrl(normalizedBaseUrl(config.baseUrl()))
                    .modelName(config.model().trim())
                    .apiKey(config.apiKey().trim())
                    .stream(stream)
                    .build();
        }
        return OpenAIChatModel.builder()
                .baseUrl(normalizedBaseUrl(config.baseUrl()))
                .modelName(config.model().trim())
                .apiKey(PLACEHOLDER_API_KEY)
                .stream(stream)
                .build();
    }

    private String cacheKey(ResolvedModelGatewayConfig config, boolean stream) {
        return String.join("|",
                String.valueOf(config.providerId()),
                String.valueOf(config.modelId()),
                normalizedBaseUrl(config.baseUrl()),
                text(config.model()),
                String.valueOf(Objects.hashCode(config.apiKey())),
                String.valueOf(config.timeoutSeconds()),
                "stream=" + stream);
    }

    private String normalizedBaseUrl(String baseUrl) {
        String trimmed = text(baseUrl);
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String text(String value) {
        return value == null ? "" : value.trim();
    }
}
