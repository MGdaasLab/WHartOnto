package com.mgdaas.whartonto.ai.api;

import com.mgdaas.whartonto.ai.service.AiProviderConfigService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai")
public class AiProviderConfigController {
    private final AiProviderConfigService service;

    public AiProviderConfigController(AiProviderConfigService service) {
        this.service = service;
    }

    @GetMapping("/providers")
    public ApiResponse<AiProviderCollectionResponse> listProviders(@PathVariable UUID projectId) {
        return ApiResponse.ok(service.listProviders(projectId));
    }

    @PostMapping("/providers")
    public ApiResponse<AiProviderConfigResponse> createProvider(
            @PathVariable UUID projectId,
            @Valid @RequestBody UpdateAiProviderConfigRequest request
    ) {
        return ApiResponse.ok(service.createProvider(projectId, request));
    }

    @PutMapping("/providers/{providerId}")
    public ApiResponse<AiProviderConfigResponse> updateProvider(
            @PathVariable UUID projectId,
            @PathVariable UUID providerId,
            @Valid @RequestBody UpdateAiProviderConfigRequest request
    ) {
        return ApiResponse.ok(service.updateProvider(projectId, providerId, request));
    }

    @DeleteMapping("/providers/{providerId}")
    public ApiResponse<Void> deleteProvider(@PathVariable UUID projectId, @PathVariable UUID providerId) {
        service.deleteProvider(projectId, providerId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/model-options")
    public ApiResponse<AiModelOptionsResponse> modelOptions(@PathVariable UUID projectId) {
        return ApiResponse.ok(service.modelOptions(projectId));
    }
}
