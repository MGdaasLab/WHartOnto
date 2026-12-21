package com.mgdaas.whartonto.ai.mapper;

import com.mgdaas.whartonto.ai.api.AiModelOptionResponse;
import com.mgdaas.whartonto.ai.model.AiProviderConfig;
import com.mgdaas.whartonto.ai.model.AiProviderModel;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface AiProviderConfigMapper {
    List<AiProviderConfig> findProvidersByProject(@Param("projectId") UUID projectId);
    Optional<AiProviderConfig> findProviderByProjectAndId(@Param("projectId") UUID projectId, @Param("id") UUID id);
    Optional<AiProviderConfig> findProviderByModelId(@Param("projectId") UUID projectId, @Param("modelId") UUID modelId);
    List<AiProviderModel> findModelsByProvider(@Param("providerId") UUID providerId, @Param("projectId") UUID projectId);
    List<AiModelOptionResponse> findEnabledModelOptions(@Param("projectId") UUID projectId);
    void insertProvider(AiProviderConfig provider);
    int updateProvider(AiProviderConfig provider);
    void insertModel(AiProviderModel model);
    int updateModel(AiProviderModel model);
    int deleteModelsNotIn(@Param("providerId") UUID providerId, @Param("ids") List<UUID> ids);
    int deleteAllModelsByProvider(@Param("providerId") UUID providerId);
    int deleteProvider(@Param("projectId") UUID projectId, @Param("id") UUID id);
    int clearProjectDefaults(@Param("projectId") UUID projectId);
    int clearProviderModelDefaults(@Param("providerId") UUID providerId);
    int markProviderDefault(@Param("projectId") UUID projectId, @Param("id") UUID id);
    Optional<AiProviderConfig> findFirstEnabledProvider(@Param("projectId") UUID projectId);
    int countByProjectAndName(@Param("projectId") UUID projectId, @Param("name") String name, @Param("excludeId") UUID excludeId);
    int countByProject(@Param("projectId") UUID projectId);
}
