package com.mgdaas.whartonto.action.api;

import com.mgdaas.whartonto.action.api.ActionDtos.ActionRunPage;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionRunSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionTypePage;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionTypeSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ExecuteActionRequest;
import com.mgdaas.whartonto.action.api.ActionDtos.RevertSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.SaveActionTypeRequest;
import com.mgdaas.whartonto.action.api.ActionDtos.SideEffectSummary;
import com.mgdaas.whartonto.action.service.ActionExecutionService;
import com.mgdaas.whartonto.action.service.ActionTypeService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class ActionController {

    private final ActionTypeService typeService;
    private final ActionExecutionService executionService;

    public ActionController(ActionTypeService typeService, ActionExecutionService executionService) {
        this.typeService = typeService;
        this.executionService = executionService;
    }

    /* ===== Action types ===== */

    @GetMapping("/action-types")
    public ApiResponse<ActionTypePage> listTypes(
            @PathVariable UUID projectId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID targetObjectTypeId,
            @RequestParam(defaultValue = "false") boolean enabledOnly,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) int size
    ) {
        return ApiResponse.ok(typeService.page(projectId, q, targetObjectTypeId, enabledOnly,
                page, Math.min(size, 200)));
    }

    @GetMapping("/action-types/{typeId}")
    public ApiResponse<ActionTypeSummary> getType(@PathVariable UUID projectId, @PathVariable UUID typeId) {
        return ApiResponse.ok(typeService.get(projectId, typeId));
    }

    @PostMapping("/action-types")
    public ApiResponse<ActionTypeSummary> createType(@PathVariable UUID projectId,
                                                     @RequestBody SaveActionTypeRequest request) {
        return ApiResponse.ok(typeService.create(projectId, request));
    }

    @PutMapping("/action-types/{typeId}")
    public ApiResponse<ActionTypeSummary> updateType(@PathVariable UUID projectId,
                                                     @PathVariable UUID typeId,
                                                     @RequestBody SaveActionTypeRequest request) {
        return ApiResponse.ok(typeService.update(projectId, typeId, request));
    }

    @PostMapping("/action-types/{typeId}/status")
    public ApiResponse<ActionTypeSummary> setStatus(@PathVariable UUID projectId,
                                                    @PathVariable UUID typeId,
                                                    @RequestBody java.util.Map<String, String> body) {
        return ApiResponse.ok(typeService.setStatus(projectId, typeId, body.get("status")));
    }

    /* ===== Execution ===== */

    @PostMapping("/action-types/{typeId}/execute")
    public ApiResponse<ActionRunSummary> execute(@PathVariable UUID projectId,
                                                 @PathVariable UUID typeId,
                                                 @RequestBody ExecuteActionRequest request) {
        return ApiResponse.ok(executionService.execute(projectId, typeId, request));
    }

    /* ===== Runs ===== */

    @GetMapping("/action-runs")
    public ApiResponse<ActionRunPage> listRuns(
            @PathVariable UUID projectId,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) int size
    ) {
        return ApiResponse.ok(executionService.pageRuns(projectId, q, page, Math.min(size, 200)));
    }

    @GetMapping("/action-runs/{runId}")
    public ApiResponse<ActionRunSummary> getRun(@PathVariable UUID projectId, @PathVariable UUID runId) {
        return ApiResponse.ok(executionService.getRun(projectId, runId));
    }

    @PostMapping("/action-runs/{runId}/revert")
    public ApiResponse<RevertSummary> revertRun(@PathVariable UUID projectId, @PathVariable UUID runId) {
        return ApiResponse.ok(executionService.revert(projectId, runId));
    }

    @GetMapping("/action-runs/{runId}/side-effects")
    public ApiResponse<List<SideEffectSummary>> listSideEffects(@PathVariable UUID projectId,
                                                                @PathVariable UUID runId) {
        return ApiResponse.ok(executionService.listSideEffects(projectId, runId));
    }

    @PostMapping("/action-runs/{runId}/side-effects/{effectId}/retry")
    public ApiResponse<SideEffectSummary> retrySideEffect(@PathVariable UUID projectId,
                                                          @PathVariable UUID runId,
                                                          @PathVariable UUID effectId) {
        return ApiResponse.ok(executionService.retrySideEffect(projectId, runId, effectId));
    }
}
