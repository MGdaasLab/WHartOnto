package com.mgdaas.whartonto.analysis.api;

import com.mgdaas.whartonto.analysis.service.AnalysisContextService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/analysis-contexts")
public class AnalysisContextController {
    private final AnalysisContextService service;

    public AnalysisContextController(AnalysisContextService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<AnalysisContextSummary> create(
            @PathVariable UUID projectId,
            @RequestBody CreateAnalysisContextRequest request
    ) {
        return ApiResponse.ok(service.create(projectId, request));
    }

    @GetMapping
    public ApiResponse<List<AnalysisContextSummary>> list(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "20") int limit
    ) {
        return ApiResponse.ok(service.listRecent(projectId, limit));
    }

    @GetMapping("/{id}")
    public ApiResponse<AnalysisContextSummary> get(@PathVariable UUID projectId, @PathVariable UUID id) {
        return ApiResponse.ok(service.get(projectId, id));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID projectId, @PathVariable UUID id) {
        service.delete(projectId, id);
        return ApiResponse.ok(null);
    }
}
