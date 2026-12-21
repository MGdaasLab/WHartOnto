package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.runtime.api.CreateObjectSetRequest;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectSetSummary;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Assertions;

/**
 * WHONTO-38 Task 5: 对象集行可见性。
 * - DYNAMIC 创建/解析走 AdvancedObjectQueryService（行过滤 + 遮蔽出口已注入）；
 * - DYNAMIC 创建于被拒类型 ⇒ ONTOLOGY_OBJECT_TYPE_NOT_FOUND（与"不存在"不可区分）；
 * - STATIC 成员解析对不可见成员"物理不存在"，total 同步修正。
 */
@SpringBootTest
@ActiveProfiles("test")
class ObjectSetServiceTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(ADMIN_USER_ID, "admin", "Admin", "a@t.cn", 0);
    private static final CurrentUser ANALYST = new CurrentUser(ANALYST_USER_ID, "analyst", "Analyst", "a@t.cn", 0);

    @Autowired
    private ObjectSetService objectSetService;
    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID projectId;
    private UUID objectTypeId;
    private UUID markingId;

    @BeforeEach
    void seedIsolatedProject() {
        projectId = UUID.randomUUID();
        objectTypeId = UUID.randomUUID();
        markingId = UUID.randomUUID();
        UUID ontologyVersionId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '对象集可见性测试项目', 'object set row visibility 隔离项目', 'ACTIVE', ?)
                """, projectId, "osv-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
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
        jdbcTemplate.update("""
                INSERT INTO security_marking (id, project_id, code, name, created_by)
                VALUES (?, ?, 'LEVEL_A', 'Level A', ?)
                """, markingId, projectId, ADMIN_USER_ID);

        insertObject("A", markingId);
        insertObject("B", null);
    }

    @AfterEach
    void dropIsolatedProject() {
        CurrentUserContext.clear();
        evaluator.evictProject(projectId);
        jdbcTemplate.update("DELETE FROM object_set_member WHERE object_set_id IN (SELECT id FROM object_set WHERE project_id = ?)", projectId);
        jdbcTemplate.update("DELETE FROM analysis_context WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_set WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @Test
    void dynamicResolveFiltersInvisibleRowsViaAdvancedSearch() throws Exception {
        CurrentUserContext.set(ADMIN);
        ObjectSetSummary created = objectSetService.create(projectId, new CreateObjectSetRequest(
                "dyn-all", null, "DYNAMIC", "PROJECT",
                new ObjectQueryRequest(objectTypeId, null, null, null, null, null)
        ));
        // H2 已知双重编码存量问题（见 McpServerEndToEndTests.objectSetCreateAndResolveRoundTrip 注释）：
        // 这里直接回写规范 query_json，让 resolve 走真实解析路径
        String canonicalQuery = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                new ObjectQueryRequest(objectTypeId, null, null, null, 0, 200));
        jdbcTemplate.update("UPDATE object_set SET query_json = ? FORMAT JSON WHERE id = ?",
                canonicalQuery, created.id());
        try {
            // admin 创建时全可见；analyst 解析时 A(marking) "物理不存在"
            CurrentUserContext.set(ANALYST);
            ObjectPage page = objectSetService.resolve(projectId, created.id(), 0, 20);

            assertThat(page.items()).extracting(item -> item.primaryKey()).containsExactly("B");
            assertThat(page.totalElements()).isEqualTo(1);
        } finally {
            CurrentUserContext.set(ADMIN);
            objectSetService.delete(projectId, created.id());
        }
    }

    @Test
    void dynamicCreationOnDeniedTypeIsHiddenAsTypeNotFound() {
        jdbcTemplate.update("""
                INSERT INTO member_data_grant (
                    id, project_id, user_id, object_type_id, property_id, action_type_id, grant_type, created_by
                ) VALUES (?, ?, ?, ?, NULL, NULL, 'OBJECT_TYPE_DENY', ?)
                """, UUID.randomUUID(), projectId, ANALYST_USER_ID, objectTypeId, ADMIN_USER_ID);
        CurrentUserContext.set(ANALYST);

        AppException exception = Assertions.assertThrows(AppException.class, () -> objectSetService.create(projectId, new CreateObjectSetRequest(
                "dyn-denied", null, "DYNAMIC", "PROJECT",
                new ObjectQueryRequest(objectTypeId, null, null, null, null, null)
        )));
        assertThat(exception.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND");
    }

    @Test
    void staticResolveFiltersInvisibleMembersAndCorrectsTotal() throws Exception {
        CurrentUserContext.set(ADMIN);
        ObjectSetSummary created = objectSetService.create(projectId, new CreateObjectSetRequest(
                "static-all", null, "STATIC", "PROJECT",
                new ObjectQueryRequest(objectTypeId, null, null, null, null, null)
        ));
        assertThat(created.memberCount()).isEqualTo(2);
        // 同 DYNAMIC 用例：规避 H2 query_json 双重编码存量问题，回写规范 JSON
        String canonicalQuery = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                new ObjectQueryRequest(objectTypeId, null, null, null, 0, 200));
        jdbcTemplate.update("UPDATE object_set SET query_json = ? FORMAT JSON WHERE id = ?",
                canonicalQuery, created.id());
        try {
            CurrentUserContext.set(ANALYST);
            ObjectPage page = objectSetService.resolve(projectId, created.id(), 0, 20);

            // A 带标记 ⇒ 不可见成员"物理不存在"，total 修正为 1
            assertThat(page.items()).extracting(item -> item.primaryKey()).containsExactly("B");
            assertThat(page.totalElements()).isEqualTo(1);

            // 摘要 memberCount 同源修正：否则 total=1/count=2 泄露"存在一行看不见的行"
            assertThat(objectSetService.get(projectId, created.id()).memberCount()).isEqualTo(1);
        } finally {
            CurrentUserContext.set(ADMIN);
            objectSetService.delete(projectId, created.id());
        }
    }

    private void insertObject(String primaryKey, UUID objectMarkingId) {
        UUID objectId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, ?)
                """,
                objectId, projectId, objectTypeId, UUID.randomUUID(), primaryKey,
                "{\"kind\":\"order\"}", "{\"kind\":\"order\"}", "f".repeat(64), UUID.randomUUID());
        if (objectMarkingId != null) {
            jdbcTemplate.update("""
                    INSERT INTO object_marking (id, project_id, object_record_id, marking_id, source, created_by)
                    VALUES (?, ?, ?, ?, 'MANUAL', ?)
                    """, UUID.randomUUID(), projectId, objectId, objectMarkingId, ADMIN_USER_ID);
        }
    }
}
