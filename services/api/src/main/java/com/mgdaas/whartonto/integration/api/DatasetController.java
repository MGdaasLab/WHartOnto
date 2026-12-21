package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.integration.service.IntegrationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/datasets")
public class DatasetController {
    private final IntegrationService integrationService;

    public DatasetController(IntegrationService integrationService) {
        this.integrationService = integrationService;
    }

    @GetMapping
    public ApiResponse<List<DatasetSummary>> listDatasets(@PathVariable UUID projectId) {
        return ApiResponse.ok(integrationService.listDatasets(projectId));
    }

    @GetMapping("/{datasetId}/fields")
    public ApiResponse<List<FieldSummary>> listFields(
            @PathVariable UUID projectId,
            @PathVariable UUID datasetId,
            // WHONTO-94: 映射详情按映射自身快照解析字段时传入;缺省仍返回数据集当前快照的字段
            @RequestParam(value = "schemaSnapshotId", required = false) UUID schemaSnapshotId
    ) {
        return ApiResponse.ok(integrationService.listFields(projectId, datasetId, schemaSnapshotId));
    }
}
