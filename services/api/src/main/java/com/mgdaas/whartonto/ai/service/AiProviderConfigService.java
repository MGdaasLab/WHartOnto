package com.mgdaas.whartonto.ai.service;

import com.mgdaas.whartonto.ai.api.AiModelOptionResponse;
import com.mgdaas.whartonto.ai.api.AiModelOptionsResponse;
import com.mgdaas.whartonto.ai.api.AiProviderCollectionResponse;
import com.mgdaas.whartonto.ai.api.AiProviderConfigResponse;
import com.mgdaas.whartonto.ai.api.UpdateAiProviderConfigRequest;
import com.mgdaas.whartonto.ai.api.UpdateAiProviderModelRequest;
import com.mgdaas.whartonto.ai.config.AiProviderTypes;
import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import com.mgdaas.whartonto.ai.mapper.AiProviderConfigMapper;
import com.mgdaas.whartonto.ai.model.AiProviderConfig;
import com.mgdaas.whartonto.ai.model.AiProviderModel;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AiProviderConfigService implements ModelGatewayConfigProvider {
    private final AiProviderConfigMapper mapper;
    private final ProjectService projectService;
    private final AuditEventService auditEventService;

    public AiProviderConfigService(
            AiProviderConfigMapper mapper,
            ProjectService projectService,
            AuditEventService auditEventService
    ) {
        this.mapper = mapper;
        this.projectService = projectService;
        this.auditEventService = auditEventService;
    }

    public AiProviderCollectionResponse listProviders(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        return toCollection(projectId, mapper.findProvidersByProject(projectId));
    }

    @Transactional
    public AiProviderConfigResponse createProvider(UUID projectId, UpdateAiProviderConfigRequest request) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_MANAGE);
        AiProviderConfig provider = toProvider(projectId, null, request);
        validate(provider);
        try {
            if (provider.isDefaultProvider()) {
                mapper.clearProjectDefaults(projectId);
            }
            mapper.insertProvider(provider);
            syncModels(provider);
        } catch (DataIntegrityViolationException exception) {
            throw aiProviderConfigConflict();
        }
        provider = mapper.findProviderByProjectAndId(projectId, provider.getId())
                .orElseThrow(() -> new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found"));
        auditEventService.record(
                projectId,
                CurrentUserContext.requireUserId(),
                "AI_PROVIDER_CREATED",
                "ai_provider_config",
                provider.getId().toString(),
                auditPayload(provider)
        );
        return AiProviderConfigResponse.from(provider);
    }

    @Transactional
    public AiProviderConfigResponse updateProvider(UUID projectId, UUID providerId, UpdateAiProviderConfigRequest request) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_MANAGE);
        AiProviderConfig existing = mapper.findProviderByProjectAndId(projectId, providerId)
                .orElseThrow(() -> new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found"));
        AiProviderConfig provider = toProvider(projectId, existing, request);
        provider.setId(providerId);
        validate(provider);
        try {
            if (provider.isDefaultProvider()) {
                mapper.clearProjectDefaults(projectId);
            }
            if (mapper.updateProvider(provider) == 0) {
                throw new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found");
            }
            syncModels(provider);
        } catch (DataIntegrityViolationException exception) {
            throw aiProviderConfigConflict();
        }
        provider = mapper.findProviderByProjectAndId(projectId, providerId)
                .orElseThrow(() -> new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found"));
        auditEventService.record(
                projectId,
                CurrentUserContext.requireUserId(),
                "AI_PROVIDER_UPDATED",
                "ai_provider_config",
                providerId.toString(),
                auditPayload(provider)
        );
        return AiProviderConfigResponse.from(provider);
    }

    @Transactional
    public void deleteProvider(UUID projectId, UUID providerId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_MANAGE);
        AiProviderConfig existing = mapper.findProviderByProjectAndId(projectId, providerId)
                .orElseThrow(() -> new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found"));
        mapper.deleteAllModelsByProvider(providerId);
        if (mapper.deleteProvider(projectId, providerId) == 0) {
            throw new AppException("AI_PROVIDER_NOT_FOUND", "AI provider not found");
        }
        if (existing.isDefaultProvider()) {
            mapper.findFirstEnabledProvider(projectId).ifPresent(next -> promoteDefaultProvider(projectId, next.getId()));
        }
        auditEventService.record(
                projectId,
                CurrentUserContext.requireUserId(),
                "AI_PROVIDER_DELETED",
                "ai_provider_config",
                providerId.toString(),
                "{\"name\":\"" + escapeJson(existing.getName()) + "\"}"
        );
    }

    public AiModelOptionsResponse modelOptions(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        List<AiModelOptionResponse> models = mapper.findEnabledModelOptions(projectId);
        UUID defaultModelId = models.stream().filter(AiModelOptionResponse::defaultModel).map(AiModelOptionResponse::id).findFirst().orElse(null);
        return new AiModelOptionsResponse(projectId, defaultModelId, models);
    }

    @Override
    public ResolvedModelGatewayConfig resolve(UUID projectId, UUID modelId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        AiProviderConfig provider = mapper.findProviderByModelId(projectId, modelId)
                .orElseThrow(() -> new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured"));
        AiProviderModel model = provider.getModels().stream()
                .filter(item -> modelId.equals(item.getId()))
                .findFirst()
                .orElseThrow(() -> new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured"));
        if (!provider.isEnabled() || !model.isEnabled()) {
            throw new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured");
        }
        return new ResolvedModelGatewayConfig(
                provider.isEnabled(),
                provider.getId(),
                model.getId(),
                blankToDefault(provider.getProviderType(), "openai-compatible"),
                blankToDefault(provider.getBaseUrl(), ""),
                blankToDefault(provider.getApiKey(), ""),
                blankToDefault(model.getModelName(), ""),
                provider.getTimeoutSeconds() <= 0 ? 60 : provider.getTimeoutSeconds(),
                notBlank(model.getModelName())
        );
    }

    private AiProviderCollectionResponse toCollection(UUID projectId, List<AiProviderConfig> providers) {
        List<AiProviderConfig> ordered = providers.stream()
                .sorted(Comparator.comparing(AiProviderConfig::isDefaultProvider).reversed().thenComparing(AiProviderConfig::getName))
                .toList();
        UUID defaultProviderId = ordered.stream().filter(AiProviderConfig::isDefaultProvider).map(AiProviderConfig::getId).findFirst().orElse(null);
        UUID defaultModelId = ordered.stream()
                .filter(AiProviderConfig::isDefaultProvider)
                .flatMap(provider -> provider.getModels().stream())
                .filter(AiProviderModel::isDefaultModel)
                .map(AiProviderModel::getId)
                .findFirst()
                .orElse(null);
        return new AiProviderCollectionResponse(
                projectId,
                defaultProviderId,
                defaultModelId,
                ordered.stream().map(AiProviderConfigResponse::from).toList()
        );
    }

    private AiProviderConfig toProvider(UUID projectId, AiProviderConfig existing, UpdateAiProviderConfigRequest request) {
        LocalDateTime now = LocalDateTime.now();
        AiProviderConfig provider = new AiProviderConfig();
        provider.setId(existing == null ? UUID.randomUUID() : existing.getId());
        provider.setProjectId(projectId);
        provider.setName(trimToNull(request.name()));
        provider.setProviderType(normalizeProviderType(request.providerType()));
        provider.setEnabled(request.enabled());
        provider.setBaseUrl(trimToNull(request.baseUrl()));
        String apiKey = trimToNull(request.apiKey());
        if (Boolean.TRUE.equals(request.clearApiKey())) {
            apiKey = null;
        } else if (apiKey == null && existing != null) {
            apiKey = trimToNull(existing.getApiKey());
        }
        provider.setApiKey(apiKey);
        int timeoutSeconds = request.timeoutSeconds() == null || request.timeoutSeconds() <= 0 ? 60 : request.timeoutSeconds();
        if (timeoutSeconds > 300) {
            throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Timeout seconds must be no greater than 300");
        }
        provider.setTimeoutSeconds(timeoutSeconds);
        provider.setDefaultProvider(Boolean.TRUE.equals(request.defaultProvider()));
        provider.setUpdatedBy(CurrentUserContext.requireUserId());
        provider.setCreatedAt(existing == null ? now : existing.getCreatedAt());
        provider.setUpdatedAt(now);
        provider.setModels(toModels(projectId, provider.getId(), request.models(), existing));
        return provider;
    }

    private List<AiProviderModel> toModels(
            UUID projectId,
            UUID providerId,
            List<UpdateAiProviderModelRequest> requests,
            AiProviderConfig existing
    ) {
        Map<UUID, AiProviderModel> existingModels = new LinkedHashMap<>();
        Map<String, AiProviderModel> existingModelsByName = new LinkedHashMap<>();
        if (existing != null) {
            for (AiProviderModel model : existing.getModels()) {
                existingModels.put(model.getId(), model);
                existingModelsByName.put(model.getModelName(), model);
            }
        }
        LocalDateTime now = LocalDateTime.now();
        List<AiProviderModel> models = new ArrayList<>();
        for (UpdateAiProviderModelRequest request : requests) {
            String normalizedModelName = trimToNull(request.modelName());
            AiProviderModel prior = request.id() == null ? existingModelsByName.get(normalizedModelName) : existingModels.get(request.id());
            AiProviderModel model = new AiProviderModel();
            model.setId(prior == null ? (request.id() == null ? UUID.randomUUID() : request.id()) : prior.getId());
            model.setProjectId(projectId);
            model.setProviderId(providerId);
            model.setDisplayName(trimToNull(request.displayName()));
            model.setModelName(normalizedModelName);
            model.setEnabled(request.enabled());
            model.setDefaultModel(request.defaultModel());
            model.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
            model.setCreatedAt(prior == null ? now : prior.getCreatedAt());
            model.setUpdatedAt(now);
            models.add(model);
        }
        return models;
    }

    private void validate(AiProviderConfig provider) {
        if (!AiProviderTypes.isSupported(provider.getProviderType())) {
            throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Unsupported AI provider type: " + provider.getProviderType());
        }
        if (mapper.countByProjectAndName(provider.getProjectId(), provider.getName(), provider.getId()) > 0) {
            throw new AppException("AI_PROVIDER_CONFIG_INVALID", "AI provider name must be unique within the project");
        }
        Set<String> modelNames = new HashSet<>();
        for (AiProviderModel model : provider.getModels()) {
            if (!modelNames.add(model.getModelName())) {
                throw new AppException("AI_PROVIDER_CONFIG_INVALID", "AI provider model names must be unique within one provider");
            }
        }
        if (provider.isEnabled()) {
            if (!notBlank(provider.getBaseUrl())) {
                throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Enabled AI provider requires baseUrl");
            }
            if (AiProviderTypes.requiresApiKey(provider.getProviderType()) && !notBlank(provider.getApiKey())) {
                throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Enabled AI provider requires apiKey");
            }
            if (provider.getModels().stream().noneMatch(AiProviderModel::isEnabled)) {
                throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Enabled AI provider requires at least one enabled model");
            }
        }
        long defaultModels = provider.getModels().stream().filter(AiProviderModel::isDefaultModel).count();
        if (!provider.getModels().isEmpty() && defaultModels != 1) {
            throw new AppException("AI_PROVIDER_CONFIG_INVALID", "AI provider requires exactly one default model");
        }
        provider.getModels().forEach(model -> {
            if (model.isDefaultModel() && !model.isEnabled()) {
                throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Default AI model must be enabled");
            }
        });
        if (provider.isDefaultProvider() && !provider.isEnabled()) {
            throw new AppException("AI_PROVIDER_CONFIG_INVALID", "Default AI provider must be enabled");
        }
    }

    private void syncModels(AiProviderConfig provider) {
        mapper.deleteAllModelsByProvider(provider.getId());
        for (AiProviderModel model : provider.getModels()) {
            mapper.insertModel(model);
        }
    }

    private void promoteDefaultProvider(UUID projectId, UUID providerId) {
        mapper.clearProjectDefaults(projectId);
        mapper.markProviderDefault(projectId, providerId);
    }

    private AppException aiProviderConfigConflict() {
        return new AppException(
                "AI_PROVIDER_CONFIG_INVALID",
                "AI provider conflicts with existing provider or model configuration"
        );
    }

    private String normalizeProviderType(String value) {
        return trimToNull(value) == null ? "" : trimToNull(value);
    }

    private String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private String blankToDefault(String value, String fallback) {
        return notBlank(value) ? value.trim() : fallback;
    }

    private boolean notBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private String auditPayload(AiProviderConfig provider) {
        StringBuilder json = new StringBuilder();
        json.append("{\"name\":\"").append(escapeJson(provider.getName())).append("\"");
        json.append(",\"providerType\":\"").append(escapeJson(provider.getProviderType())).append("\"");
        json.append(",\"enabled\":").append(provider.isEnabled());
        json.append(",\"defaultProvider\":").append(provider.isDefaultProvider());
        json.append(",\"models\":[");
        for (int index = 0; index < provider.getModels().size(); index++) {
            AiProviderModel model = provider.getModels().get(index);
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"displayName\":\"").append(escapeJson(model.getDisplayName())).append("\"");
            json.append(",\"modelName\":\"").append(escapeJson(model.getModelName())).append("\"");
            json.append(",\"enabled\":").append(model.isEnabled());
            json.append(",\"defaultModel\":").append(model.isDefaultModel());
            json.append('}');
        }
        json.append("]}");
        return json.toString();
    }

    private String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }
}
