package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.integration.service.IntegrationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/data-sources")
public class DataSourceController {
    private final IntegrationService integrationService;

    public DataSourceController(IntegrationService integrationService) {
        this.integrationService = integrationService;
    }

    @GetMapping
    public ApiResponse<List<DataSourceSummary>> listDataSources(@PathVariable UUID projectId) {
        return ApiResponse.ok(integrationService.listDataSources(projectId));
    }

    @GetMapping("/{sourceId}")
    public ApiResponse<DataSourceDetail> getDataSource(
            @PathVariable UUID projectId,
            @PathVariable UUID sourceId
    ) {
        return ApiResponse.ok(integrationService.getDataSource(projectId, sourceId));
    }

    @PostMapping
    public ApiResponse<DataSourceSummary> createDataSource(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateDataSourceRequest request
    ) {
        return ApiResponse.ok(integrationService.createDataSource(projectId, request));
    }

    @PostMapping("/test-connection")
    public ApiResponse<ConnectionTestResponse> testConnectionConfig(
            @PathVariable UUID projectId,
            @Valid @RequestBody TestDataSourceConnectionRequest request
    ) {
        return ApiResponse.ok(integrationService.testConnection(projectId, request));
    }

    @PatchMapping("/{sourceId}")
    public ApiResponse<DataSourceSummary> updateDataSource(
            @PathVariable UUID projectId,
            @PathVariable UUID sourceId,
            @Valid @RequestBody UpdateDataSourceRequest request
    ) {
        return ApiResponse.ok(integrationService.updateDataSource(projectId, sourceId, request));
    }

    @DeleteMapping("/{sourceId}")
    public ApiResponse<Void> deleteDataSource(
            @PathVariable UUID projectId,
            @PathVariable UUID sourceId
    ) {
        integrationService.deleteDataSource(projectId, sourceId);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{sourceId}/test-connection")
    public ApiResponse<ConnectionTestResponse> testConnection(
            @PathVariable UUID projectId,
            @PathVariable UUID sourceId
    ) {
        return ApiResponse.ok(integrationService.testConnection(projectId, sourceId));
    }

    @PostMapping("/{sourceId}/discover-schema")
    public ApiResponse<SchemaDiscoveryResponse> discoverSchema(
            @PathVariable UUID projectId,
            @PathVariable UUID sourceId
    ) {
        return ApiResponse.ok(integrationService.discoverSchema(projectId, sourceId));
    }
}
