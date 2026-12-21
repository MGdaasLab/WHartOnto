package com.mgdaas.whartonto.authz.model;

import java.util.Set;
import java.util.UUID;

/**
 * WHONTO-38 数据访问画像：后续任务消费的判定契约。
 * unrestricted=true 时 accessibleMarkingIds 为 null 语义（不参与行过滤）。
 */
public record DataAccessProfile(
        boolean unrestricted,
        Set<UUID> accessibleMarkingIds,
        Set<UUID> allMarkingIds,
        Set<UUID> objectTypeDenies,
        Set<UUID> propertyViewDenies,
        Set<String> propertyViewDenyCodes,
        Set<UUID> propertyEditDenies,
        Set<UUID> actionApplyDenies
) {
    public boolean rowFilterNeeded() {
        return !unrestricted && accessibleMarkingIds != null
                && !accessibleMarkingIds.containsAll(allMarkingIds);
    }

    public boolean typeVisible(UUID objectTypeId) {
        return unrestricted || !objectTypeDenies.contains(objectTypeId);
    }

    public boolean propertyViewable(UUID propertyId) {
        return unrestricted || !propertyViewDenies.contains(propertyId);
    }

    public boolean propertyEditable(UUID propertyId) {
        return unrestricted || !propertyEditDenies.contains(propertyId);
    }

    public boolean actionExecutable(UUID actionTypeId) {
        return unrestricted || !actionApplyDenies.contains(actionTypeId);
    }

    /**
     * brief 草案里的静态工厂名 unrestricted() 与 record 组件访问器 unrestricted() 冲突
     * （record 不允许同名不同返回类型的静态方法），故工厂更名；访问器名称保持契约不变。
     */
    public static DataAccessProfile unrestrictedProfile() {
        return new DataAccessProfile(true, null, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
    }
}
