package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.config.AiProviderTypes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiProviderTypesTests {
    @Test
    void privateAndOllamaUseFallbackToolPlanning() {
        assertThat(AiProviderTypes.supportsNativeToolCalls("private")).isFalse();
        assertThat(AiProviderTypes.supportsNativeToolCalls("ollama")).isFalse();
    }

    @Test
    void openAiCompatibleProvidersSupportNativeToolCallsByDefault() {
        assertThat(AiProviderTypes.supportsNativeToolCalls("openai-compatible")).isTrue();
        assertThat(AiProviderTypes.supportsNativeToolCalls("deepseek")).isTrue();
        assertThat(AiProviderTypes.supportsNativeToolCalls("qwen")).isTrue();
    }
}
