package com.mgdaas.whartonto.authz.api;

import com.mgdaas.whartonto.authz.service.MarkingCatalogService;
import com.mgdaas.whartonto.authz.service.MarkingRuleService;
import com.mgdaas.whartonto.authz.service.MemberGrantService;
import com.mgdaas.whartonto.authz.service.ObjectMarkingService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * WHONTO-38 Task 9：数据权限管理面。除 me 外全部端点 MEMBER_MANAGE；
 * me 仅要求项目成员（任意角色）——前端为普通成员门控 UI 读取自身 deny 集。
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/data-permissions")
public class DataPermissionController {

    private final MarkingCatalogService markingCatalogService;
    private final MarkingRuleService markingRuleService;
    private final MemberGrantService memberGrantService;
    private final ObjectMarkingService objectMarkingService;

    public DataPermissionController(MarkingCatalogService markingCatalogService,
                                    MarkingRuleService markingRuleService,
                                    MemberGrantService memberGrantService,
                                    ObjectMarkingService objectMarkingService) {
        this.markingCatalogService = markingCatalogService;
        this.markingRuleService = markingRuleService;
        this.memberGrantService = memberGrantService;
        this.objectMarkingService = objectMarkingService;
    }

    /* ===== 标记目录 ===== */

    @GetMapping("/markings")
    public ApiResponse<List<DataPermissionDtos.MarkingView>> listMarkings(@PathVariable UUID projectId) {
        return ApiResponse.ok(markingCatalogService.list(projectId));
    }

    @PostMapping("/markings")
    public ApiResponse<DataPermissionDtos.MarkingView> createMarking(
            @PathVariable UUID projectId,
            @Valid @RequestBody DataPermissionDtos.MarkingRequest request
    ) {
        return ApiResponse.ok(markingCatalogService.create(projectId, request));
    }

    @PatchMapping("/markings/{markingId}")
    public ApiResponse<DataPermissionDtos.MarkingView> updateMarking(
            @PathVariable UUID projectId,
            @PathVariable UUID markingId,
            @Valid @RequestBody DataPermissionDtos.MarkingUpdateRequest request
    ) {
        return ApiResponse.ok(markingCatalogService.update(projectId, markingId, request));
    }

    @DeleteMapping("/markings/{markingId}")
    public ApiResponse<Void> deleteMarking(@PathVariable UUID projectId, @PathVariable UUID markingId) {
        markingCatalogService.delete(projectId, markingId);
        return ApiResponse.ok(null);
    }

    /* ===== 规则 ===== */

    @GetMapping("/marking-rules")
    public ApiResponse<List<DataPermissionDtos.MarkingRuleView>> listRules(@PathVariable UUID projectId) {
        return ApiResponse.ok(markingRuleService.list(projectId));
    }

    @PostMapping("/marking-rules")
    public ApiResponse<DataPermissionDtos.MarkingRuleView> createRule(
            @PathVariable UUID projectId,
            @Valid @RequestBody DataPermissionDtos.MarkingRuleRequest request
    ) {
        return ApiResponse.ok(markingRuleService.create(projectId, request));
    }

    @PatchMapping("/marking-rules/{ruleId}")
    public ApiResponse<DataPermissionDtos.MarkingRuleView> updateRule(
            @PathVariable UUID projectId,
            @PathVariable UUID ruleId,
            @Valid @RequestBody DataPermissionDtos.MarkingRuleUpdateRequest request
    ) {
        return ApiResponse.ok(markingRuleService.update(projectId, ruleId, request));
    }

    @DeleteMapping("/marking-rules/{ruleId}")
    public ApiResponse<Void> deleteRule(@PathVariable UUID projectId, @PathVariable UUID ruleId) {
        markingRuleService.delete(projectId, ruleId);
        return ApiResponse.ok(null);
    }

    @PostMapping("/marking-rules/{ruleId}/backfill")
    public ApiResponse<DataPermissionDtos.BackfillResult> backfillRule(
            @PathVariable UUID projectId,
            @PathVariable UUID ruleId
    ) {
        return ApiResponse.ok(markingRuleService.backfill(projectId, ruleId));
    }

    /* ===== 成员授权 ===== */

    @GetMapping("/members")
    public ApiResponse<List<DataPermissionDtos.MemberGrantSummary>> listMembers(@PathVariable UUID projectId) {
        return ApiResponse.ok(memberGrantService.listMembers(projectId));
    }

    @GetMapping("/members/{userId}")
    public ApiResponse<DataPermissionDtos.MemberGrantDetail> getMember(
            @PathVariable UUID projectId,
            @PathVariable UUID userId
    ) {
        return ApiResponse.ok(memberGrantService.getMember(projectId, userId));
    }

    @PutMapping("/members/{userId}")
    public ApiResponse<DataPermissionDtos.MemberGrantDetail> replaceMemberGrants(
            @PathVariable UUID projectId,
            @PathVariable UUID userId,
            @Valid @RequestBody DataPermissionDtos.MemberGrantPutRequest request
    ) {
        return ApiResponse.ok(memberGrantService.replaceGrants(projectId, userId, request));
    }

    /* ===== 手动打标 ===== */

    @PostMapping("/object-markings")
    public ApiResponse<DataPermissionDtos.ObjectMarkingResult> applyObjectMarking(
            @PathVariable UUID projectId,
            @Valid @RequestBody DataPermissionDtos.ObjectMarkingRequest request
    ) {
        return ApiResponse.ok(objectMarkingService.apply(projectId, request));
    }

    @DeleteMapping("/object-markings")
    public ApiResponse<DataPermissionDtos.ObjectMarkingRemovalResult> removeObjectMarking(
            @PathVariable UUID projectId,
            @Valid @RequestBody DataPermissionDtos.ObjectMarkingRequest request
    ) {
        return ApiResponse.ok(objectMarkingService.remove(projectId, request));
    }

    /* ===== me ===== */

    @GetMapping("/me")
    public ApiResponse<DataPermissionDtos.DataPermissionMe> me(@PathVariable UUID projectId) {
        return ApiResponse.ok(memberGrantService.me(projectId));
    }
}
