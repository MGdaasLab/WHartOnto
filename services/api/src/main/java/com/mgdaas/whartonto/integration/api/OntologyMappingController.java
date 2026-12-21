package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.integration.service.IntegrationService;
import com.mgdaas.whartonto.integration.service.MappingDraftService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ontology-mappings")
public class OntologyMappingController {
    private final IntegrationService integrationService;
    private final MappingDraftService mappingDraftService;

    public OntologyMappingController(
            IntegrationService integrationService,
            MappingDraftService mappingDraftService
    ) {
        this.integrationService = integrationService;
        this.mappingDraftService = mappingDraftService;
    }

    @GetMapping
    public ApiResponse<List<MappingSummary>> listMappings(@PathVariable UUID projectId) {
        return ApiResponse.ok(integrationService.listMappings(projectId));
    }

    @PostMapping
    public ApiResponse<MappingSummary> createMapping(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateMappingRequest request
    ) {
        return ApiResponse.ok(integrationService.createMapping(projectId, request));
    }

    @PutMapping("/{mappingId}")
    public ApiResponse<MappingSummary> updateMapping(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId,
            @Valid @RequestBody CreateMappingRequest request
    ) {
        return ApiResponse.ok(integrationService.updateMapping(projectId, mappingId, request));
    }

    @GetMapping("/{mappingId}")
    public ApiResponse<MappingSummary> getMapping(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(integrationService.getMapping(projectId, mappingId));
    }

    @PostMapping("/{mappingId}/draft")
    public ApiResponse<MappingDraftPreparationResponse> prepareDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(mappingDraftService.prepare(projectId, mappingId));
    }

    @GetMapping("/{mappingId}/draft")
    public ApiResponse<MappingDraftSummary> getDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(mappingDraftService.get(projectId, mappingId));
    }

    @PutMapping("/{mappingId}/draft")
    public ApiResponse<MappingDraftSummary> updateDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId,
            @Valid @RequestBody UpdateMappingDraftRequest request
    ) {
        return ApiResponse.ok(mappingDraftService.save(projectId, mappingId, request));
    }

    @PostMapping("/{mappingId}/draft/validate")
    public ApiResponse<MappingValidationResponse> validateDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(mappingDraftService.validate(projectId, mappingId));
    }

    @PostMapping("/{mappingId}/draft/apply")
    public ApiResponse<MappingSummary> applyDraft(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(mappingDraftService.apply(projectId, mappingId));
    }

    @PostMapping("/{mappingId}/validate")
    public ApiResponse<MappingValidationResponse> validateMapping(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(integrationService.validateMapping(projectId, mappingId));
    }

    @PostMapping("/{mappingId}/activate")
    public ApiResponse<MappingSummary> activateMapping(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(integrationService.activateMapping(projectId, mappingId));
    }

    @PostMapping("/{mappingId}/archive")
    public ApiResponse<MappingSummary> archiveMapping(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(integrationService.archiveMapping(projectId, mappingId));
    }
}
