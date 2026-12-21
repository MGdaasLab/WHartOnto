package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.runtime.api.ObjectTraversalRequest;
import com.mgdaas.whartonto.runtime.api.ObjectTraversalResult;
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

/**
 * WHONTO-38 Task 5: traversal BFS 邻居行可见性。
 * 零 clearance 用户的不可见邻居"物理不存在"：不入结果、不展开、不产边；
 * PROJECT_ADMIN 直通全图。种子图 S→H→V，H 带标记。
 */
@SpringBootTest
@ActiveProfiles("test")
class ObjectTraversalServiceTests {

    private static final UUID ADMIN_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(ADMIN_USER_ID, "admin", "Admin", "a@t.cn", 0);
    private static final CurrentUser ANALYST = new CurrentUser(ANALYST_USER_ID, "analyst", "Analyst", "a@t.cn", 0);

    @Autowired
    private ObjectTraversalService traversalService;
    @Autowired
    private DataAccessEvaluator evaluator;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID projectId;
    private UUID objectTypeId;
    private UUID markingId;
    private UUID seedLinkTypeId;

    @BeforeEach
    void seedIsolatedGraph() {
        projectId = UUID.randomUUID();
        objectTypeId = UUID.randomUUID();
        markingId = UUID.randomUUID();
        seedLinkTypeId = UUID.randomUUID();
        UUID ontologyVersionId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '遍历可见性测试项目', 'traversal row visibility 隔离项目', 'ACTIVE', ?)
                """, projectId, "trv-" + projectId.toString().substring(0, 8), ADMIN_USER_ID);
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

        // 图：S(可见起点) → H(带标记) → V(可见)。H 是唯一被挡住的中间节点。
        insertObject("S", null);
        insertObject("H", markingId);
        insertObject("V", null);
        insertLink("S", "H", seedLinkTypeId);
        insertLink("H", "V", seedLinkTypeId);
    }

    @AfterEach
    void dropIsolatedProject() {
        CurrentUserContext.clear();
        evaluator.evictProject(projectId);
        jdbcTemplate.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_link WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbcTemplate.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @Test
    void invisibleNeighborIsNeitherReturnedNorExpandedForZeroClearanceUser() {
        CurrentUserContext.set(ANALYST);

        ObjectTraversalResult result = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), null, null, 2, 100
        ));

        // H 不可见 ⇒ 不入结果；H 也不展开 ⇒ depth 2 不会经 H 摸到 V，整图只剩起点
        assertThat(result.nodes()).extracting(node -> node.object().primaryKey()).containsExactly("S");
        assertThat(result.edges()).isEmpty();
        assertThat(result.reachedDepth()).isZero();
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void adminSeesTheWholeGraphThroughTheMarkedNode() {
        CurrentUserContext.set(ADMIN);

        ObjectTraversalResult result = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), null, null, 2, 100
        ));

        assertThat(result.nodes()).extracting(node -> node.object().primaryKey()).containsExactly("S", "H", "V");
        assertThat(result.nodes()).extracting(ObjectTraversalResult.TraversalNode::depth).containsExactly(0, 1, 2);
        assertThat(result.edges()).hasSize(2);
        assertThat(result.reachedDepth()).isEqualTo(2);
    }

    @Test
    void invisibleNeighborDoesNotConsumeTheNodeBudget() {
        CurrentUserContext.set(ANALYST);

        // maxNodes=1：起点已占满预算。若不可见邻居参与预算/截断判定会误报 truncated
        ObjectTraversalResult result = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), null, null, 2, 1
        ));

        assertThat(result.nodes()).extracting(node -> node.object().primaryKey()).containsExactly("S");
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void groupsCountNeighborsBeyondNodeBudget() {
        CurrentUserContext.set(ADMIN);
        UUID sharedLinkTypeId = UUID.randomUUID();
        insertObject("X", null);
        // S→H 与 S→X 用同一个关系类型：groups 按 DISTINCT 邻居计 2，而 maxNodes=2 只装得下 S、H
        insertLink("S", "H", sharedLinkTypeId);
        insertLink("S", "X", sharedLinkTypeId);

        ObjectTraversalResult result = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), "OUTGOING", null, 1, 2
        ));

        assertThat(result.nodes()).extracting(node -> node.object().primaryKey())
                .containsExactlyInAnyOrder("S", "H");
        assertThat(result.truncated()).isTrue();
        // groups 统计截断前的全量邻居，不受 maxNodes 影响
        assertThat(result.groups()).filteredOn(group -> group.linkTypeId().equals(sharedLinkTypeId))
                .singleElement()
                .satisfies(group -> {
                    assertThat(group.count()).isEqualTo(2);
                    assertThat(group.neighborObjectTypeId()).isEqualTo(objectTypeId);
                    assertThat(group.direction()).isEqualTo("OUTGOING");
                });
    }

    @Test
    void groupsRespectRowVisibility() {
        insertObject("X", null);
        // 与 S→H 同关系类型；H 带标记，X 不带标记
        insertLink("S", "X", seedLinkTypeId);

        CurrentUserContext.set(ANALYST);
        ObjectTraversalResult forAnalyst = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), "OUTGOING", null, 1, 100
        ));
        // 零 clearance 看不到 H ⇒ groups 只统计可见的 X
        assertThat(forAnalyst.groups()).singleElement().satisfies(group -> {
            assertThat(group.linkTypeId()).isEqualTo(seedLinkTypeId);
            assertThat(group.count()).isEqualTo(1);
        });

        CurrentUserContext.set(ADMIN);
        ObjectTraversalResult forAdmin = traversalService.traverse(projectId, new ObjectTraversalRequest(
                objectTypeId, ObjectQueryService.encodeObjectKey("S"), "OUTGOING", null, 1, 100
        ));
        assertThat(forAdmin.groups()).singleElement().satisfies(group -> {
            assertThat(group.linkTypeId()).isEqualTo(seedLinkTypeId);
            assertThat(group.count()).isEqualTo(2);
        });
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

    private void insertLink(String sourcePrimaryKey, String targetPrimaryKey) {
        insertLink(sourcePrimaryKey, targetPrimaryKey, UUID.randomUUID());
    }

    private void insertLink(String sourcePrimaryKey, String targetPrimaryKey, UUID linkTypeId) {
        UUID sourceId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = ?", UUID.class,
                projectId, sourcePrimaryKey);
        UUID targetId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE project_id = ? AND primary_key = ?", UUID.class,
                projectId, targetPrimaryKey);
        jdbcTemplate.update("""
                INSERT INTO object_link (
                    id, project_id, link_type_id, source_object_id, target_object_id,
                    link_mapping_id, source_version
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), projectId, linkTypeId, sourceId, targetId,
                UUID.randomUUID(), UUID.randomUUID());
    }
}
