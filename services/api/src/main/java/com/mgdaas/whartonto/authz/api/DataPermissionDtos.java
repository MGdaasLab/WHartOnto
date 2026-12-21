package com.mgdaas.whartonto.authz.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

/**
 * WHONTO-38 Task 9：数据权限管理面 DTO。
 * 字段命名与 Task 10 前端契约（camelCase）对齐。
 */
public final class DataPermissionDtos {
    private DataPermissionDtos() {
    }

    /* ===== 标记目录 ===== */

    public record MarkingRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            String color
    ) {
    }

    public record MarkingUpdateRequest(
            @NotBlank String name,
            String description,
            String color
    ) {
    }

    public record MarkingView(
            UUID id,
            String code,
            String name,
            String description,
            String color,
            String createdAt,
            String updatedAt
    ) {
    }

    /* ===== 规则 ===== */

    /**
     * @param condition QueryExpression 结构；null = 恒真规则（匹配该类型全部行）
     */
    public record MarkingRuleRequest(
            @NotBlank String name,
            @NotNull UUID objectTypeId,
            @NotNull UUID markingId,
            JsonNode condition,
            Boolean enabled
    ) {
    }

    public record MarkingRuleUpdateRequest(
            String name,
            UUID objectTypeId,
            UUID markingId,
            JsonNode condition,
            Boolean enabled
    ) {
    }

    /**
     * @param condition 原始条件表达式（QueryExpression JSON；null 表示恒真规则）
     * @param conditionSummary 条件可读摘要（属性显示名 + 中文/符号操作符，如「区域 = 华东 且 (金额 ≥ 10000)」；
     *                         恒真为「恒真（匹配全部行）」），供列表/弹窗直接展示
     */
    public record MarkingRuleView(
            UUID id,
            String name,
            UUID objectTypeId,
            UUID markingId,
            JsonNode condition,
            String conditionSummary,
            boolean enabled,
            String createdAt,
            String updatedAt
    ) {
    }

    /**
     * @param evaluated 本次回填遍历评估的该类型行数
     * @param matched 本规则条件命中的行数（含命中但已有标记的行——回填口径，二次回填不再恒为 0）
     * @param applied 本次回填实际新增的打标行数（既有 MANUAL/RULE 行不重复计数）
     */
    public record BackfillResult(
            UUID ruleId,
            long evaluated,
            long matched,
            long applied
    ) {
    }

    /* ===== 成员授权 ===== */

    public record GrantEntry(
            @NotBlank String grantType,
            UUID objectTypeId,
            UUID propertyId,
            UUID actionTypeId
    ) {
    }

    public record MemberGrantPutRequest(
            @NotNull List<GrantEntry> grants,
            @NotNull List<UUID> clearanceMarkingIds,
            String reason
    ) {
    }

    public record MemberGrantSummary(
            UUID userId,
            String username,
            String displayName,
            String role,
            long grantCount,
            long clearanceCount
    ) {
    }

    public record MemberGrantDetail(
            UUID userId,
            List<GrantEntry> grants,
            List<UUID> clearanceMarkingIds
    ) {
    }

    /* ===== 手动打标 ===== */

    public record ObjectMarkingRequest(
            @NotEmpty List<UUID> objectIds,
            @NotNull UUID markingId,
            String reason
    ) {
    }

    public record ObjectMarkingResult(
            int applied
    ) {
    }

    public record ObjectMarkingRemovalResult(
            int removed
    ) {
    }

    /* ===== me ===== */

    public record DataPermissionMe(
            boolean unrestricted,
            List<UUID> objectTypeDenyIds,
            List<String> propertyViewDenyCodes,
            List<UUID> propertyEditDenyIds,
            List<UUID> actionApplyDenyIds,
            List<UUID> clearanceMarkingIds,
            List<UUID> allMarkingIds
    ) {
    }
}
