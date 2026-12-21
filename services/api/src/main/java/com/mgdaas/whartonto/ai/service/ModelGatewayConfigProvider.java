package com.mgdaas.whartonto.ai.service;

import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;

import java.util.UUID;

public interface ModelGatewayConfigProvider {
    ResolvedModelGatewayConfig resolve(UUID projectId, UUID modelId);
}
