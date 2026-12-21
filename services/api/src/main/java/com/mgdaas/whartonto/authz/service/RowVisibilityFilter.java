package com.mgdaas.whartonto.authz.service;

import com.mgdaas.whartonto.authz.model.DataAccessProfile;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
/**
 * WHONTO-38 Task 3：行级可见性判定的共享出口。
 *
 * sqlFragment：profile 需要行过滤（rowFilterNeeded，即部分集或空集 clearance）时产出
 * 可注入 RuntimeMapper 的 Fragment（clearanceIds 为用户 clearance 集；空列表表示零
 * clearance，SQL 侧退化为"任何带标记行都不可见"），否则 Optional.empty()（admin /
 * 零配置 / 全集 clearance 直通，零开销）。
 *
 * visible：内存判定（遍历/批量装载后二次过滤用），语义与 SQL 谓词一致：
 * 行标记集 ⊆ clearance 集才可见。
 */
public final class RowVisibilityFilter {

    /** clearanceIds 空列表 = 零 clearance：全部带标记行不可见（无标记行不受影响）。 */
    public record Fragment(List<UUID> clearanceIds) {
        public Fragment {
            clearanceIds = List.copyOf(clearanceIds);
        }

        /** MyBatis/OGNL 按 JavaBean 解析 @Param("filter") 属性，record 访问器需此桥接。 */
        public List<UUID> getClearanceIds() {
            return clearanceIds;
        }
    }

    private RowVisibilityFilter() {
    }

    public static Optional<Fragment> sqlFragment(DataAccessProfile profile) {
        if (!profile.rowFilterNeeded()) {
            return Optional.empty();
        }
        return Optional.of(new Fragment(List.copyOf(profile.accessibleMarkingIds())));
    }

    public static boolean visible(Set<UUID> rowMarkingIds, DataAccessProfile profile) {
        if (!profile.rowFilterNeeded()) {
            return true;
        }
        return profile.accessibleMarkingIds().containsAll(rowMarkingIds);
    }
}
