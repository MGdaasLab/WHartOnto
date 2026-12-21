package com.mgdaas.whartonto.integration.secret;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record SplitDataSourceConfig(String sanitizedConfigJson, Map<String, String> secrets) {
    public SplitDataSourceConfig {
        secrets = Collections.unmodifiableMap(new LinkedHashMap<>(secrets));
    }
}
