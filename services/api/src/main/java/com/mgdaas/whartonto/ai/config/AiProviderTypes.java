package com.mgdaas.whartonto.ai.config;

import java.util.Set;

public final class AiProviderTypes {
    private static final Set<String> SUPPORTED_PROVIDER_TYPES = Set.of(
            "openai-compatible",
            "openai",
            "azure-openai",
            "deepseek",
            "qwen",
            "zhipu",
            "moonshot",
            "baichuan",
            "ollama",
            "private"
    );
    private static final Set<String> OPTIONAL_API_KEY_PROVIDER_TYPES = Set.of("ollama", "private");
    private static final Set<String> FALLBACK_TOOL_PLAN_PROVIDER_TYPES = Set.of("ollama", "private");

    private AiProviderTypes() {
    }

    public static boolean isSupported(String providerType) {
        return SUPPORTED_PROVIDER_TYPES.contains(providerType);
    }

    public static boolean requiresApiKey(String providerType) {
        return !OPTIONAL_API_KEY_PROVIDER_TYPES.contains(providerType);
    }

    public static boolean supportsNativeToolCalls(String providerType) {
        return !FALLBACK_TOOL_PLAN_PROVIDER_TYPES.contains(providerType);
    }
}
