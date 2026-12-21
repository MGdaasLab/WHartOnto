package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.runtime.service.FunnelRunService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.List;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/funnel-runs")
public class FunnelRunController {
    private final FunnelRunService service;

    public FunnelRunController(FunnelRunService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<FunnelRunSummary> create(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateFunnelRunRequest request
    ) {
        return ApiResponse.ok(service.create(projectId, request));
    }

    @GetMapping
    public ApiResponse<List<FunnelRunSummary>> list(
            @PathVariable UUID projectId,
            @RequestParam UUID datasetVersionId
    ) {
        return ApiResponse.ok(service.list(projectId, datasetVersionId));
    }

    @GetMapping("/{runId}")
    public ApiResponse<FunnelRunSummary> get(
            @PathVariable UUID projectId,
            @PathVariable UUID runId
    ) {
        return ApiResponse.ok(service.get(projectId, runId));
    }
}
