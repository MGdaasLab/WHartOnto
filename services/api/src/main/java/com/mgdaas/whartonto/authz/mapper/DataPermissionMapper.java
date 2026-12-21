package com.mgdaas.whartonto.authz.mapper;

import com.mgdaas.whartonto.authz.model.MarkingRule;
import com.mgdaas.whartonto.authz.model.MemberDataGrant;
import com.mgdaas.whartonto.authz.model.MemberMarkingClearance;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.model.SecurityMarking;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface DataPermissionMapper {
    List<SecurityMarking> findMarkingsByProject(@Param("projectId") UUID projectId);

    List<MemberDataGrant> findGrantsByProjectAndUser(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    List<MemberMarkingClearance> findClearancesByProjectAndUser(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    /** PROPERTY_VIEW_DENY 授权联查 ontology_property 取属性 code；缺行时跳过（防御）。 */
    List<String> findPropertyViewDenyCodes(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    int countMarkingsByProject(@Param("projectId") UUID projectId);

    int countGrantsByProject(@Param("projectId") UUID projectId);

    int countClearancesByProject(@Param("projectId") UUID projectId);

    /** WHONTO-38 Task 7：该类型全部 enabled marking 规则（condition_json 含在行内，服务层解析）。 */
    List<MarkingRule> findEnabledRulesByType(@Param("projectId") UUID projectId,
                                             @Param("objectTypeId") UUID objectTypeId);

    /**
     * WHONTO-38 Task 7：规则命中后的 object_marking UPSERT。
     * 冲突键 (object_record_id, marking_id)；既有 MANUAL 行不覆盖（DO UPDATE 带 source <> 'MANUAL' 守卫）。
     */
    int upsertRuleObjectMarking(ObjectMarking marking);

    /**
     * 回填计数变体：仅当 (object_record_id, marking_id) 无既有行时插入，否则不动既有行
     * （含 MANUAL 守卫语义——MANUAL 行不覆盖）。返回插入行数（0 = 既有行原样保留）。
     */
    int insertRuleObjectMarkingIfAbsent(ObjectMarking marking);

    /* ===== Task 9 管理面 CRUD ===== */

    SecurityMarking findMarking(@Param("projectId") UUID projectId, @Param("id") UUID id);

    SecurityMarking findMarkingByCode(@Param("projectId") UUID projectId, @Param("code") String code);

    int insertMarking(SecurityMarking marking);

    int updateMarking(@Param("projectId") UUID projectId,
                      @Param("id") UUID id,
                      @Param("name") String name,
                      @Param("description") String description,
                      @Param("color") String color);

    int deleteMarking(@Param("projectId") UUID projectId, @Param("id") UUID id);

    int countObjectMarkingsByMarking(@Param("projectId") UUID projectId, @Param("markingId") UUID markingId);

    int countRulesByMarking(@Param("projectId") UUID projectId, @Param("markingId") UUID markingId);

    int deleteClearancesByMarking(@Param("projectId") UUID projectId, @Param("markingId") UUID markingId);

    List<MarkingRule> findRulesByProject(@Param("projectId") UUID projectId);

    MarkingRule findRule(@Param("projectId") UUID projectId, @Param("id") UUID id);

    MarkingRule findRuleByName(@Param("projectId") UUID projectId, @Param("name") String name);

    int insertRule(MarkingRule rule);

    int updateRule(@Param("projectId") UUID projectId,
                   @Param("id") UUID id,
                   @Param("name") String name,
                   @Param("objectTypeId") UUID objectTypeId,
                   @Param("markingId") UUID markingId,
                   @Param("conditionJson") String conditionJson,
                   @Param("enabled") Boolean enabled);

    int deleteRule(@Param("projectId") UUID projectId, @Param("id") UUID id);

    /** 回填分页：id 游标遍历该类型全部未删除行（管理面专用，绕过行可见性过滤）。 */
    List<com.mgdaas.whartonto.runtime.model.ObjectRecord> findObjectRecordsAfter(
            @Param("projectId") UUID projectId,
            @Param("objectTypeId") UUID objectTypeId,
            @Param("afterId") UUID afterId,
            @Param("limit") int limit);

    /** 手动打标专用 UPSERT：无条件覆盖为 source='MANUAL'（与规则的 source&lt;&gt;'MANUAL' 守卫互补）。 */
    int upsertManualObjectMarking(ObjectMarking marking);

    int deleteObjectMarking(@Param("projectId") UUID projectId,
                            @Param("objectRecordId") UUID objectRecordId,
                            @Param("markingId") UUID markingId);

    /* ===== 成员授权 ===== */

    List<MemberDataGrant> findGrantsByProject(@Param("projectId") UUID projectId);

    List<MemberMarkingClearance> findClearancesByProject(@Param("projectId") UUID projectId);

    int deleteGrantsByUser(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    int deleteClearancesByUser(@Param("projectId") UUID projectId, @Param("userId") UUID userId);

    int insertGrant(MemberDataGrant grant);

    int insertClearance(MemberMarkingClearance clearance);
}
