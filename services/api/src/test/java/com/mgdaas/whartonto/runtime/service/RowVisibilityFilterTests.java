package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-38 Task 3: RowVisibilityFilter 纯单元测试（不依赖 Spring）。
 * 语义表（brief 最终版，fullClearance 字段已删除）：
 *  unrestricted / clearance ⊇ allMarkingIds → Optional.empty()（不注入谓词）
 *  clearance 部分集                        → Fragment 含 clearanceIds
 *  clearance 空集                           → Fragment 含空 clearanceIds（有标记行全部不可见）
 */
class RowVisibilityFilterTests {

    private static DataAccessProfile profile(Set<UUID> accessible, Set<UUID> all) {
        return new DataAccessProfile(false, accessible, all, Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
    }

    @Test
    void unrestrictedProfileYieldsNoFragment() {
        assertThat(RowVisibilityFilter.sqlFragment(DataAccessProfile.unrestrictedProfile())).isEmpty();
    }

    @Test
    void fullCatalogClearanceYieldsNoFragment() {
        UUID markingA = UUID.randomUUID();
        UUID markingB = UUID.randomUUID();
        var profile = profile(Set.of(markingA, markingB), Set.of(markingA, markingB));

        assertThat(RowVisibilityFilter.sqlFragment(profile)).isEmpty();
    }

    @Test
    void partialClearanceYieldsFragmentWithClearanceIds() {
        UUID markingA = UUID.randomUUID();
        UUID markingB = UUID.randomUUID();
        var profile = profile(Set.of(markingA), Set.of(markingA, markingB));

        var fragment = RowVisibilityFilter.sqlFragment(profile);

        assertThat(fragment).isPresent();
        assertThat(fragment.get().clearanceIds()).containsExactly(markingA);
    }

    @Test
    void zeroClearanceYieldsFragmentWithEmptyClearanceIds() {
        UUID markingA = UUID.randomUUID();
        UUID markingB = UUID.randomUUID();
        var profile = profile(Set.of(), Set.of(markingA, markingB));

        var fragment = RowVisibilityFilter.sqlFragment(profile);

        assertThat(fragment).isPresent();
        assertThat(fragment.get().clearanceIds()).isEmpty();
    }

    @Test
    void visibleMatchesSubsetSemantics() {
        UUID markingA = UUID.randomUUID();
        UUID markingB = UUID.randomUUID();
        var partial = profile(Set.of(markingA), Set.of(markingA, markingB));
        var zero = profile(Set.of(), Set.of(markingA, markingB));

        // 无标记行永远可见（不收紧）
        assertThat(RowVisibilityFilter.visible(Set.of(), partial)).isTrue();
        assertThat(RowVisibilityFilter.visible(Set.of(), zero)).isTrue();
        // 行标记集 ⊆ clearance 才可见
        assertThat(RowVisibilityFilter.visible(Set.of(markingA), partial)).isTrue();
        assertThat(RowVisibilityFilter.visible(Set.of(markingA, markingB), partial)).isFalse();
        // 零 clearance ⇒ 任何有标记行不可见
        assertThat(RowVisibilityFilter.visible(Set.of(markingA), zero)).isFalse();
    }

    @Test
    void visiblePassesEverythingThroughForUnrestrictedProfile() {
        assertThat(RowVisibilityFilter.visible(Set.of(UUID.randomUUID()), DataAccessProfile.unrestrictedProfile()))
                .isTrue();
    }
}
