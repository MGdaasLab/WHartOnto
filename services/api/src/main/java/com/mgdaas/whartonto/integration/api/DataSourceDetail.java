package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.DataSourceType;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record DataSourceDetail(
        UUID id,
        UUID projectId,
        String name,
        String code,
        DataSourceType type,
        String status,
        Integer configVersion,
        Map<String, Object> config,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
