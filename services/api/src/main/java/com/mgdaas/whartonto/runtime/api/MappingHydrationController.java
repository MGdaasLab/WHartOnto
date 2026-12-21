package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.runtime.service.MappingHydrationService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/hydration-runs")
public class MappingHydrationController {
    private final MappingHydrationService service;

    public MappingHydrationController(MappingHydrationService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<MappingHydrationRunSummary> create(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId
    ) {
        return ApiResponse.ok(service.create(projectId, mappingId));
    }

    @GetMapping
    public ApiResponse<List<MappingHydrationRunSummary>> list(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit
    ) {
        return ApiResponse.ok(service.list(projectId, mappingId, limit));
    }

    @PostMapping("/{datasetVersionId}/retry")
    public ApiResponse<MappingHydrationRunSummary> retry(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId,
            @PathVariable UUID datasetVersionId
    ) {
        return ApiResponse.ok(service.retry(projectId, mappingId, datasetVersionId));
    }

    @PostMapping("/{datasetVersionId}/restart")
    public ApiResponse<MappingHydrationRunSummary> restart(
            @PathVariable UUID projectId,
            @PathVariable UUID mappingId,
            @PathVariable UUID datasetVersionId
    ) {
        return ApiResponse.ok(service.restart(projectId, mappingId, datasetVersionId));
    }
}
