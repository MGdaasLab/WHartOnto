package com.mgdaas.whartonto.ai.agent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record FallbackToolCall(String name, Map<String, Object> arguments) {
    public FallbackToolCall {
        arguments = arguments == null || arguments.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }
}
