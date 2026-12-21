package com.mgdaas.whartonto.ai.api;

import java.util.List;
import java.util.UUID;

public record AiProviderCollectionResponse(
        UUID projectId,
        UUID defaultProviderId,
        UUID defaultModelId,
        List<AiProviderConfigResponse> providers
) {
}
