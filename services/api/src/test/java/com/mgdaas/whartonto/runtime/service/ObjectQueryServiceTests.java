package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.runtime.api.ObjectLinkPage;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Assertions;

/**
 * WHONTO-38 Task 3: ObjectQueryService 行可见性注入的集成测试。
 * 每个用例创建隔离项目（随机 id）：analyst 无 clearance ⇒ 有标记行"物理不存在"；
 * PROJECT_ADMIN / 全集 clearance ⇒ 直通。清理时同步失效 evaluator 缓存。
 */
@SpringBootTest
@ActiveProfiles("test")
class ObjectQueryServiceTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(ADMIN_USER_ID, "admin", "Admin", "a@t.cn", 0);
    private static final CurrentUser ANALYST = new CurrentUser(ANALYST_USER_ID, "analyst", "Analyst", "a@t.cn", 0);

    @Autowired
    private ObjectQueryService queryService;
    @Autowired
    private RuntimeMapper runtimeMapper;
    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID projectId;
    private UUID objectTypeId;
    private UUID markingA;
    private UUID markingB;

    @BeforeEach
    void seedIsolatedProject() {
        projectId = UUID.randomUUID();
        objectTypeId = UUID.randomUUID();
        markingA = UUID.randomUUID();
        markingB = UUID.randomUUID();
        UUID ontologyVersionId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '行可见性测试项目', 'row visibility 隔离项目', 'ACTIVE', ?)
                """, projectId, "rvs-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'PROJECT_ADMIN')",
                UUID.randomUUID(), projectId, ADMIN_USER_ID
        );
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, 'ANALYST')",
                UUID.randomUUID(), projectId, ANALYST_USER_ID
        );
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, 'orders', 'Orders', 'ACTIVE', ?)
                """, objectTypeId, projectId, ADMIN_USER_ID);
        // 两级密标：A 高保密，B 普通（部分 clearance 场景需要两个不同 marking）
        insertMarking(markingA, "LEVEL_A");
        insertMarking(markingB, "LEVEL_B");

        insertObject("A", ontologyVersionId, markingA);
        insertObject("B", ontologyVersionId, null);
        insertObject("C", ontologyVersionId, markingB);
    }

    @AfterEach
    void dropIsolatedProject() {
        CurrentUserContext.clear();
        evaluator.evictProject(projectId);
        jdbcTemplate.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_link WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_property_contribution WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @Test
    void zeroClearanceUserSeesMarkedRowsAsPhysicallyMissing() {
        CurrentUserContext.set(ANALYST);

        ObjectPage page = queryService.list(projectId, objectTypeId, 0, 20);

        // A(markingA) 与 C(markingB) 皆有标记且 analyst 无任何 clearance ⇒ 全部不可见
        assertThat(page.items()).extracting("primaryKey").containsExactly("B");
        assertThat(page.totalElements()).isEqualTo(1);

        AppException exception = Assertions.assertThrows(AppException.class,
                () -> queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("A")));
        assertThat(exception.getErrorCode()).isEqualTo("OBJECT_RECORD_NOT_FOUND");
    }

    @Test
    void partialClearanceHidesOnlyRowsCarryingUnclearedMarkings() {
        insertClearance(ANALYST_USER_ID, markingA);
        CurrentUserContext.set(ANALYST);

        ObjectPage page = queryService.list(projectId, objectTypeId, 0, 20);

        // clearance={markingA}：A 可见，无标记 B 可见，C(markingB) 不可见
        assertThat(page.items()).extracting("primaryKey").containsExactly("A", "B");
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("A")).primaryKey())
                .isEqualTo("A");
        AppException exception = Assertions.assertThrows(AppException.class,
                () -> queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("C")));
        assertThat(exception.getErrorCode()).isEqualTo("OBJECT_RECORD_NOT_FOUND");
    }

    @Test
    void fullClearanceUserPassesThroughWithoutFiltering() {
        insertClearance(ANALYST_USER_ID, markingA);
        insertClearance(ANALYST_USER_ID, markingB);
        CurrentUserContext.set(ANALYST);

        ObjectPage page = queryService.list(projectId, objectTypeId, 0, 20);

        assertThat(page.items()).extracting("primaryKey").containsExactly("A", "B", "C");
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("C")).primaryKey())
                .isEqualTo("C");
    }

    @Test
    void projectAdminBypassesRowFilteringEntirely() {
        CurrentUserContext.set(ADMIN);

        ObjectPage page = queryService.list(projectId, objectTypeId, 0, 20);

        // PROJECT_ADMIN ⇒ unrestricted 直通，不注入谓词
        assertThat(page.items()).extracting("primaryKey").containsExactly("A", "B", "C");
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("A")).primaryKey())
                .isEqualTo("A");
    }

    @Test
    void linksExcludeInvisibleNeighborsAndKeepTotalConsistent() {
        UUID objectAId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = 'A'", UUID.class, projectId);
        UUID objectBId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = 'B'", UUID.class, projectId);
        insertLink(objectBId, objectAId);
        String bKey = ObjectQueryService.encodeObjectKey("B");

        CurrentUserContext.set(ANALYST);
        ObjectPage filtered = queryService.list(projectId, objectTypeId, 0, 20);
        assertThat(filtered.totalElements()).isEqualTo(1);

        ObjectLinkPage hidden = queryService.links(projectId, objectTypeId, bKey, "BOTH", null, 0, 20);
        assertThat(hidden.items()).isEmpty();
        assertThat(hidden.totalElements()).isZero();

        CurrentUserContext.set(ADMIN);
        ObjectLinkPage visible = queryService.links(projectId, objectTypeId, bKey, "BOTH", null, 0, 20);
        assertThat(visible.items()).hasSize(1);
        assertThat(visible.items().get(0).neighbor().primaryKey()).isEqualTo("A");
        assertThat(visible.totalElements()).isEqualTo(1);
    }

    @Test
    void objectTypeDenyHidesDeniedTypeFromDataPlane() {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, ?, NULL, NULL, 'OBJECT_TYPE_DENY', ?)
                """, UUID.randomUUID(), projectId, ANALYST_USER_ID, objectTypeId, ADMIN_USER_ID);
        CurrentUserContext.set(ANALYST);

        AppException listDenied = Assertions.assertThrows(AppException.class,
                () -> queryService.list(projectId, objectTypeId, 0, 20));
        assertThat(listDenied.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND");

        AppException getDenied = Assertions.assertThrows(AppException.class,
                () -> queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("A")));
        assertThat(getDenied.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND");
    }

    @Test
    void findObjectMarkingsReturnsSeededMarkingsForTheProject() {
        UUID objectAId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = 'A'", UUID.class, projectId);
        UUID objectBId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = 'B'", UUID.class, projectId);

        List<com.mgdaas.whartonto.authz.model.ObjectMarking> markings =
                runtimeMapper.findObjectMarkings(projectId, List.of(objectAId, objectBId));

        assertThat(markings).hasSize(1);
        assertThat(markings.get(0).getObjectRecordId()).isEqualTo(objectAId);
        assertThat(markings.get(0).getMarkingId()).isEqualTo(markingA);
        assertThat(markings.get(0).getSource()).isEqualTo("MANUAL");
    }

    @Test
    void viewDeniedPropertyIsMaskedOnGetOutlet() {
        UUID propertyId = insertOntologyProperty(objectTypeId, "bank_account");
        // 全集 clearance ⇒ 行过滤不生效，仅属性遮蔽生效（隔离遮蔽与行可见性两条机制）
        insertClearance(ANALYST_USER_ID, markingA);
        insertClearance(ANALYST_USER_ID, markingB);
        insertPropertyViewDenyGrant(ANALYST_USER_ID, propertyId);
        CurrentUserContext.set(ANALYST);

        var summary = queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("B"));

        // key 保留、值固定遮蔽；未受限属性原样
        assertThat(summary.properties().path("bank_account").asText()).isEqualTo("***");
        assertThat(summary.properties().path("kind").asText()).isEqualTo("order");

        // unrestricted 用户（PROJECT_ADMIN）不被遮蔽
        CurrentUserContext.set(ADMIN);
        var adminSummary = queryService.get(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("B"));
        assertThat(adminSummary.properties().path("bank_account").asText()).isEqualTo("6222000011112222");
    }

    @Test
    void viewDeniedPropertyIsMaskedOnListOutlet() {
        UUID propertyId = insertOntologyProperty(objectTypeId, "bank_account");
        insertClearance(ANALYST_USER_ID, markingA);
        insertClearance(ANALYST_USER_ID, markingB);
        insertPropertyViewDenyGrant(ANALYST_USER_ID, propertyId);
        CurrentUserContext.set(ANALYST);

        ObjectPage page = queryService.list(projectId, objectTypeId, 0, 20);

        assertThat(page.items())
                .allSatisfy(item -> assertThat(item.properties().path("bank_account").asText()).isEqualTo("***"));
    }

    @Test
    void viewDeniedPropertyIsMaskedOnLineageOutlet() {
        UUID propertyId = insertOntologyProperty(objectTypeId, "bank_account");
        insertClearance(ANALYST_USER_ID, markingA);
        insertClearance(ANALYST_USER_ID, markingB);
        insertPropertyViewDenyGrant(ANALYST_USER_ID, propertyId);
        UUID objectId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = 'B'", UUID.class, projectId);
        insertContribution(objectId, "bank_account", "\"6222000011112222\"", true);
        insertContribution(objectId, "kind", "\"order\"", false);
        CurrentUserContext.set(ANALYST);

        var lineages = queryService.lineage(projectId, objectTypeId, ObjectQueryService.encodeObjectKey("B"));

        // lineage 值同属性 View 语义遮蔽：deny code 的贡献值遮蔽，其余原样
        assertThat(lineages).extracting("propertyCode").containsExactly("bank_account", "kind");
        var masked = lineages.stream()
                .filter(item -> "bank_account".equals(item.propertyCode())).findFirst().orElseThrow();
        var open = lineages.stream()
                .filter(item -> "kind".equals(item.propertyCode())).findFirst().orElseThrow();
        assertThat(masked.value().asText()).isEqualTo("***");
        assertThat(open.value().asText()).isEqualTo("order");
    }

    private UUID insertOntologyProperty(UUID typeId, String code) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, 'STRING')
                """, id, projectId, typeId, code, code);
        return id;
    }

    private void insertPropertyViewDenyGrant(UUID userId, UUID propertyId) {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, NULL, ?, NULL, 'PROPERTY_VIEW_DENY', ?)
                """, UUID.randomUUID(), projectId, userId, propertyId, ADMIN_USER_ID);
    }

    private void insertContribution(UUID objectRecordId, String propertyCode, String valueJson, boolean winner) {
        jdbcTemplate.update("""
                INSERT INTO object_property_contribution (
                    id, project_id, object_record_id, mapping_id, property_code, value_json,
                    source_version, source_run_id, source_priority, conflict_policy, winner
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ?, ?, 20, 'PRIORITY', ?)
                """, UUID.randomUUID(), projectId, objectRecordId, UUID.randomUUID(), propertyCode, valueJson,
                UUID.randomUUID(), UUID.randomUUID(), winner);
    }

    private void insertMarking(UUID id, String code) {
        jdbcTemplate.update("""
                INSERT INTO security_marking (id, project_id, code, name, created_by)
                VALUES (?, ?, ?, ?, ?)
                """, id, projectId, code, code, ADMIN_USER_ID);
    }

    private void insertClearance(UUID userId, UUID markingId) {
        jdbcTemplate.update("""
                INSERT INTO member_marking_clearance (id, project_id, user_id, marking_id, granted_by)
                VALUES (?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, userId, markingId, ADMIN_USER_ID);
    }

    private void insertObject(String primaryKey, UUID ontologyVersionId, UUID markingId) {
        UUID objectId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, ?)
                """,
                objectId, projectId, objectTypeId, ontologyVersionId, primaryKey,
                "{\"kind\":\"order\",\"bank_account\":\"6222000011112222\"}",
                "{\"kind\":\"order\",\"bank_account\":\"6222000011112222\"}", "f".repeat(64), UUID.randomUUID());
        if (markingId != null) {
            jdbcTemplate.update("""
                    INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source, created_by)
                    VALUES (?, ?, ?, ?, 'MANUAL', ?)
                    """, UUID.randomUUID(), projectId, objectId, markingId, ADMIN_USER_ID);
        }
    }

    private void insertLink(UUID sourceObjectId, UUID targetObjectId) {
        jdbcTemplate.update("""
                INSERT INTO object_link (
                    id, project_id, link_type_id, source_object_id, target_object_id,
                    link_mapping_id, source_version
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, UUID.randomUUID(), sourceObjectId, targetObjectId,
                UUID.randomUUID(), UUID.randomUUID());
    }
}
