package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.runtime.service.ObjectSetService;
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
@RequestMapping("/api/v1/projects/{projectId}/object-sets")
public class ObjectSetController {
    private final ObjectSetService service;

    public ObjectSetController(ObjectSetService service) { this.service = service; }

    @PostMapping
    public ApiResponse<ObjectSetSummary> create(@PathVariable UUID projectId, @RequestBody CreateObjectSetRequest request) {
        return ApiResponse.ok(service.create(projectId, request));
    }

    @GetMapping
    public ApiResponse<List<ObjectSetSummary>> list(@PathVariable UUID projectId) {
        return ApiResponse.ok(service.list(projectId));
    }

    @GetMapping("/{id}")
    public ApiResponse<ObjectSetSummary> get(@PathVariable UUID projectId, @PathVariable UUID id) {
        return ApiResponse.ok(service.get(projectId, id));
    }

    @PostMapping("/{id}/resolve")
    public ApiResponse<ObjectPage> resolve(@PathVariable UUID projectId, @PathVariable UUID id,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return ApiResponse.ok(service.resolve(projectId, id, page, size));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID projectId, @PathVariable UUID id) {
        service.delete(projectId, id);
        return ApiResponse.ok(null);
    }
}
