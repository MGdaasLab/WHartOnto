package com.mgdaas.whartonto.analysis.api;

import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.service.ObjectAggregationService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ObjectAggregationController {
    private final ObjectAggregationService service;

    public ObjectAggregationController(ObjectAggregationService service) {
        this.service = service;
    }

    @PostMapping("/object-query/aggregate")
    public ApiResponse<AggregationResult> aggregate(
            @PathVariable UUID projectId,
            @RequestBody AggregationRequest request
    ) {
        return ApiResponse.ok(service.aggregate(projectId, request));
    }
}
