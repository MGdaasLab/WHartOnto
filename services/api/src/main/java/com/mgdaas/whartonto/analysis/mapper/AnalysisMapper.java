package com.mgdaas.whartonto.analysis.mapper;

import com.mgdaas.whartonto.analysis.model.AnalysisContext;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnalysisMapper {
    void insertAnalysisContext(AnalysisContext context);

    List<AnalysisContext> findRecentAnalysisContexts(
            @Param("projectId") UUID projectId,
            @Param("userId") UUID userId,
            @Param("limit") int limit
    );

    Optional<AnalysisContext> findAnalysisContext(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    int markAnalysisContextConsumed(
            @Param("id") UUID id,
            @Param("consumedAt") java.time.LocalDateTime consumedAt
    );

    int deleteAnalysisContext(@Param("projectId") UUID projectId, @Param("id") UUID id);

    void insertQuiverDashboard(com.mgdaas.whartonto.analysis.model.QuiverDashboard dashboard);

    List<com.mgdaas.whartonto.analysis.model.QuiverDashboard> findVisibleQuiverDashboards(
            @Param("projectId") UUID projectId,
            @Param("userId") UUID userId
    );

    Optional<com.mgdaas.whartonto.analysis.model.QuiverDashboard> findQuiverDashboard(
            @Param("projectId") UUID projectId,
            @Param("id") UUID id
    );

    int updateQuiverDashboard(com.mgdaas.whartonto.analysis.model.QuiverDashboard dashboard);

    int deleteQuiverDashboard(@Param("projectId") UUID projectId, @Param("id") UUID id);
}
