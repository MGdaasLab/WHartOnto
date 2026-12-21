package com.mgdaas.whartonto.ai.api;

import java.util.List;
import java.util.UUID;

public record AiModelOptionsResponse(
        UUID projectId,
        UUID defaultModelId,
        List<AiModelOptionResponse> models
) {
}
