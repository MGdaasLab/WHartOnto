package com.mgdaas.whartonto.authz.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-38 Task 2: DataAccessEvaluator 判定核心的集成测试。
 * 每个用例创建隔离项目（随机 id）避免污染种子数据与 evaluator 缓存。
 */
@SpringBootTest
@ActiveProfiles("test")
class DataAccessEvaluatorTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID projectId;

    @BeforeEach
    void createIsolatedProject() {
        projectId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '数据权限判定测试项目', 'authz evaluator 隔离项目', 'ACTIVE', ?)
                """, projectId, "authz-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
        jdbcTemplate.update("""
                INSERT INTO project_member (id, project_id, user_id, role)
                VALUES (?, ?, ?, 'PROJECT_ADMIN')
                """, UUID.randomUUID(), projectId, ADMIN_USER_ID);
        jdbcTemplate.update("""
                INSERT INTO project_member (id, project_id, user_id, role)
                VALUES (?, ?, ?, 'ANALYST')
                """, UUID.randomUUID(), projectId, ANALYST_USER_ID);
    }

    @AfterEach
    void dropIsolatedProject() {
        evaluator.evictProject(projectId);
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM marking_rule WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM action_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @Test
    void projectAdminIsUnrestrictedDespiteExistingConfig() {
        UUID deniedType = insertObjectType("orders");
        insertMarking("CONFIDENTIAL");
        // 即便 admin 自己名下挂着 deny 授权且项目有 marking，PROJECT_ADMIN 依然不受限
        insertGrant(ADMIN_USER_ID, "OBJECT_TYPE_DENY", deniedType, null, null);

        var profile = evaluator.profile(projectId, ADMIN_USER_ID);

        assertThat(profile.unrestricted()).isTrue();
        assertThat(profile.rowFilterNeeded()).isFalse();
        assertThat(profile.typeVisible(deniedType)).isTrue();
        assertThat(profile.actionExecutable(UUID.randomUUID())).isTrue();
    }

    @Test
    void zeroConfigProjectYieldsUnrestrictedForRegularMember() {
        // 项目内无任何 marking / grant / clearance 行 ⇒ 零配置直通
        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        assertThat(profile.unrestricted()).isTrue();
        assertThat(profile.rowFilterNeeded()).isFalse();
        assertThat(profile.typeVisible(UUID.randomUUID())).isTrue();
        assertThat(profile.propertyViewable(UUID.randomUUID())).isTrue();
    }

    @Test
    void grantBearingUserGetsRestrictedProfileWithDenySets() {
        UUID deniedType = insertObjectType("orders");
        UUID markingId = insertMarking("CONFIDENTIAL");
        insertGrant(ANALYST_USER_ID, "OBJECT_TYPE_DENY", deniedType, null, null);

        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        assertThat(profile.unrestricted()).isFalse();
        assertThat(profile.objectTypeDenies()).containsExactly(deniedType);
        assertThat(profile.allMarkingIds()).containsExactly(markingId);
        assertThat(profile.accessibleMarkingIds()).isEmpty();
        // 无 clearance：可见 marking 集是全目录真子集 ⇒ 需要行过滤
        assertThat(profile.rowFilterNeeded()).isTrue();
        assertThat(profile.typeVisible(deniedType)).isFalse();
        assertThat(profile.typeVisible(UUID.randomUUID())).isTrue();
    }

    @Test
    void fullCatalogClearanceMeansNoRowFilter() {
        UUID markingA = insertMarking("LEVEL_A");
        UUID markingB = insertMarking("LEVEL_B");
        insertClearance(ANALYST_USER_ID, markingA);
        insertClearance(ANALYST_USER_ID, markingB);

        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        // clearance 存在 ⇒ 项目非零配置（unrestricted=false），但 clearance 覆盖全目录 ⇒ 无需行过滤
        assertThat(profile.unrestricted()).isFalse();
        assertThat(profile.accessibleMarkingIds()).containsExactlyInAnyOrder(markingA, markingB);
        assertThat(profile.allMarkingIds()).containsExactlyInAnyOrder(markingA, markingB);
        assertThat(profile.rowFilterNeeded()).isFalse();
    }

    @Test
    void evictProjectForcesReloadOfCachedProfile() {
        UUID firstType = insertObjectType("orders");
        UUID secondType = insertObjectType("shipments");
        insertGrant(ANALYST_USER_ID, "OBJECT_TYPE_DENY", firstType, null, null);

        var first = evaluator.profile(projectId, ANALYST_USER_ID);
        assertThat(first.objectTypeDenies()).containsExactly(firstType);

        // TTL 窗口内直接插库不应反映到 profile（缓存生效的证据）
        insertGrant(ANALYST_USER_ID, "OBJECT_TYPE_DENY", secondType, null, null);
        var cached = evaluator.profile(projectId, ANALYST_USER_ID);
        assertThat(cached.objectTypeDenies()).containsExactly(firstType);

        // 失效后重新装载
        evaluator.evictProject(projectId);
        var reloaded = evaluator.profile(projectId, ANALYST_USER_ID);
        assertThat(reloaded.objectTypeDenies()).containsExactlyInAnyOrder(firstType, secondType);
    }

    @Test
    void fourGrantTypesLoadIntoTheirOwnDenySets() {
        UUID objectTypeId = insertObjectType("orders");
        UUID propertyId = insertProperty(objectTypeId, "customer_level");
        UUID actionTypeId = insertActionType(objectTypeId, "freeze_order");
        insertMarking("CONFIDENTIAL");
        insertGrant(ANALYST_USER_ID, "OBJECT_TYPE_DENY", objectTypeId, null, null);
        insertGrant(ANALYST_USER_ID, "PROPERTY_VIEW_DENY", null, propertyId, null);
        insertGrant(ANALYST_USER_ID, "PROPERTY_EDIT_DENY", null, propertyId, null);
        insertGrant(ANALYST_USER_ID, "ACTION_APPLY_DENY", null, null, actionTypeId);

        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        assertThat(profile.unrestricted()).isFalse();
        assertThat(profile.objectTypeDenies()).containsExactly(objectTypeId);
        assertThat(profile.propertyViewDenies()).containsExactly(propertyId);
        assertThat(profile.propertyViewDenyCodes()).containsExactly("customer_level");
        assertThat(profile.propertyEditDenies()).containsExactly(propertyId);
        assertThat(profile.actionApplyDenies()).containsExactly(actionTypeId);
        assertThat(profile.typeVisible(objectTypeId)).isFalse();
        assertThat(profile.propertyViewable(propertyId)).isFalse();
        assertThat(profile.propertyEditable(propertyId)).isFalse();
        assertThat(profile.actionExecutable(actionTypeId)).isFalse();
    }

    @Test
    void propertyViewDenyCodesJoinSkipsGrantsWithoutOntologyPropertyRow() {
        UUID objectTypeId = insertObjectType("orders");
        UUID realProperty = insertProperty(objectTypeId, "real_secret");
        UUID ghostProperty = UUID.randomUUID();
        insertMarking("CONFIDENTIAL");
        insertGrant(ANALYST_USER_ID, "PROPERTY_VIEW_DENY", null, realProperty, null);
        // H2 镜像无外键：可以插入指向不存在 ontology_property 行的授权
        insertGrant(ANALYST_USER_ID, "PROPERTY_VIEW_DENY", null, ghostProperty, null);

        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        // id 维度两条都装载；code 维度只保留能联查到 ontology_property 的那条
        assertThat(profile.propertyViewDenies()).containsExactlyInAnyOrder(realProperty, ghostProperty);
        assertThat(profile.propertyViewDenyCodes()).containsExactly("real_secret");
    }

    @Test
    void unknownGrantTypeValuesAreIgnoredDefensively() {
        // H2 镜像无 CHECK 约束：脏数据不得让 evaluator 崩溃或误装载
        insertMarking("CONFIDENTIAL");
        insertGrant(ANALYST_USER_ID, "SOMETHING_ELSE", UUID.randomUUID(), null, null);

        var profile = evaluator.profile(projectId, ANALYST_USER_ID);

        assertThat(profile.unrestricted()).isFalse();
        assertThat(profile.objectTypeDenies()).isEmpty();
        assertThat(profile.propertyViewDenies()).isEmpty();
        assertThat(profile.propertyEditDenies()).isEmpty();
        assertThat(profile.actionApplyDenies()).isEmpty();
    }

    private UUID insertMarking(String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO security_marking (id, project_id, code, name, created_by)
                VALUES (?, ?, ?, ?, ?)
                """, id, projectId, code, code, ADMIN_USER_ID);
        return id;
    }

    private UUID insertObjectType(String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                """, id, projectId, code, code, ADMIN_USER_ID);
        return id;
    }

    private UUID insertProperty(UUID objectTypeId, String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, 'STRING')
                """, id, projectId, objectTypeId, code, code);
        return id;
    }

    private UUID insertActionType(UUID objectTypeId, String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO action_type (id, project_id, code, name, target_object_type_id, status)
                VALUES (?, ?, ?, ?, ?, 'ENABLED')
                """, id, projectId, code, code, objectTypeId);
        return id;
    }

    private void insertGrant(UUID userId, String grantType, UUID objectTypeId, UUID propertyId, UUID actionTypeId) {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, userId, objectTypeId, propertyId, actionTypeId, grantType, ADMIN_USER_ID);
    }

    private void insertClearance(UUID userId, UUID markingId) {
        jdbcTemplate.update("""
                INSERT INTO member_marking_clearance (id, project_id, user_id, marking_id, granted_by)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, userId, markingId, ADMIN_USER_ID);
    }
}
