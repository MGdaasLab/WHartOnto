package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.runtime.service.DatasetVersionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class DatasetVersionController {
    private final DatasetVersionService service;

    public DatasetVersionController(DatasetVersionService service) {
        this.service = service;
    }

    @PostMapping("/datasets/{datasetId}/versions")
    public ApiResponse<DatasetVersionSummary> create(
            @PathVariable UUID projectId,
            @PathVariable UUID datasetId,
            @Valid @RequestBody CreateDatasetVersionRequest request
    ) {
        return ApiResponse.ok(service.create(projectId, datasetId, request));
    }

    @PostMapping("/dataset-versions/{versionId}/commit")
    public ApiResponse<DatasetVersionSummary> commit(
            @PathVariable UUID projectId,
            @PathVariable UUID versionId,
            @Valid @RequestBody CommitDatasetVersionRequest request
    ) {
        return ApiResponse.ok(service.commit(projectId, versionId, request));
    }

    @PostMapping("/dataset-versions/{versionId}/abort")
    public ApiResponse<DatasetVersionSummary> abort(
            @PathVariable UUID projectId,
            @PathVariable UUID versionId
    ) {
        return ApiResponse.ok(service.abort(projectId, versionId));
    }

    @GetMapping("/datasets/{datasetId}/versions")
    public ApiResponse<List<DatasetVersionSummary>> list(
            @PathVariable UUID projectId,
            @PathVariable UUID datasetId
    ) {
        return ApiResponse.ok(service.list(projectId, datasetId));
    }

    @GetMapping("/dataset-versions/{versionId}")
    public ApiResponse<DatasetVersionSummary> get(
            @PathVariable UUID projectId,
            @PathVariable UUID versionId
    ) {
        return ApiResponse.ok(service.get(projectId, versionId));
    }
}
