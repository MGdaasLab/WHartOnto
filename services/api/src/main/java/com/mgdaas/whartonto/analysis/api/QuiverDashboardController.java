package com.mgdaas.whartonto.analysis.api;

import com.mgdaas.whartonto.analysis.service.QuiverDashboardService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/v1/projects/{projectId}/quiver-dashboards")
public class QuiverDashboardController {
    private final QuiverDashboardService service;

    public QuiverDashboardController(QuiverDashboardService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<QuiverDashboardSummary> create(
            @PathVariable UUID projectId,
            @RequestBody SaveQuiverDashboardRequest request
    ) {
        return ApiResponse.ok(service.create(projectId, request));
    }

    @GetMapping
    public ApiResponse<List<QuiverDashboardSummary>> list(@PathVariable UUID projectId) {
        return ApiResponse.ok(service.list(projectId));
    }

    @GetMapping("/{id}")
    public ApiResponse<QuiverDashboardSummary> get(@PathVariable UUID projectId, @PathVariable UUID id) {
        return ApiResponse.ok(service.get(projectId, id));
    }

    @PutMapping("/{id}")
    public ApiResponse<QuiverDashboardSummary> update(
            @PathVariable UUID projectId,
            @PathVariable UUID id,
            @RequestBody SaveQuiverDashboardRequest request
    ) {
        return ApiResponse.ok(service.update(projectId, id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID projectId, @PathVariable UUID id) {
        service.delete(projectId, id);
        return ApiResponse.ok(null);
    }
}
