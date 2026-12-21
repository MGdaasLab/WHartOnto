package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.runtime.service.ObjectQueryService;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.service.AdvancedObjectQueryService;
import com.mgdaas.whartonto.runtime.service.ObjectTraversalService;

import java.util.UUID;
import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ObjectQueryController {
    private final ObjectQueryService service;
    private final AdvancedObjectQueryService advancedService;
    private final ObjectTraversalService traversalService;

    public ObjectQueryController(ObjectQueryService service, AdvancedObjectQueryService advancedService,
                                 ObjectTraversalService traversalService) {
        this.service = service;
        this.advancedService = advancedService;
        this.traversalService = traversalService;
    }

    @GetMapping("/object-types/{objectTypeId}/objects")
    public ApiResponse<ObjectPage> list(
            @PathVariable UUID projectId,
            @PathVariable UUID objectTypeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) int size
    ) {
        return ApiResponse.ok(service.list(projectId, objectTypeId, page, Math.min(size, 200)));
    }

    @GetMapping("/object-types/{objectTypeId}/objects/{objectKey}")
    public ApiResponse<ObjectRecordSummary> get(
            @PathVariable UUID projectId,
            @PathVariable UUID objectTypeId,
            @PathVariable String objectKey
    ) {
        return ApiResponse.ok(service.get(projectId, objectTypeId, objectKey));
    }

    @GetMapping("/object-types/{objectTypeId}/objects/{objectKey}/lineage")
    public ApiResponse<List<ObjectPropertyLineageSummary>> lineage(
            @PathVariable UUID projectId,
            @PathVariable UUID objectTypeId,
            @PathVariable String objectKey
    ) {
        return ApiResponse.ok(service.lineage(projectId, objectTypeId, objectKey));
    }

    @GetMapping("/object-types/{objectTypeId}/objects/{objectKey}/links")
    public ApiResponse<ObjectLinkPage> links(
            @PathVariable UUID projectId,
            @PathVariable UUID objectTypeId,
            @PathVariable String objectKey,
            @RequestParam(defaultValue = "BOTH") String direction,
            @RequestParam(required = false) UUID linkTypeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) int size
    ) {
        return ApiResponse.ok(service.links(
                projectId, objectTypeId, objectKey, direction, linkTypeId, page, Math.min(size, 200)
        ));
    }

    @PostMapping("/object-query/search")
    public ApiResponse<ObjectPage> search(@PathVariable UUID projectId, @RequestBody ObjectQueryRequest request) {
        return ApiResponse.ok(advancedService.search(projectId, request));
    }

    @PostMapping("/object-query/traverse")
    public ApiResponse<ObjectTraversalResult> traverse(
            @PathVariable UUID projectId,
            @RequestBody ObjectTraversalRequest request
    ) {
        return ApiResponse.ok(traversalService.traverse(projectId, request));
    }
}
