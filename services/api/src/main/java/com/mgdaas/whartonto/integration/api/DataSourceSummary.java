package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceType;

import java.time.LocalDateTime;
import java.util.UUID;

public record DataSourceSummary(
        UUID id,
        UUID projectId,
        String name,
        String code,
        DataSourceType type,
        String status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static DataSourceSummary from(DataSource dataSource) {
        return new DataSourceSummary(
                dataSource.getId(),
                dataSource.getProjectId(),
                dataSource.getName(),
                dataSource.getCode(),
                dataSource.getType(),
                dataSource.getStatus(),
                dataSource.getCreatedAt(),
                dataSource.getUpdatedAt()
        );
    }
}
