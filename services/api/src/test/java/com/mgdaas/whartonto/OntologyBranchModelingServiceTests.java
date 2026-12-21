package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.api.CreateBranchProposalRequest;
import com.mgdaas.whartonto.ontology.api.CreateBranchRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeUpdateRequest;
import com.mgdaas.whartonto.ontology.api.ObjectTypeRequest;
import com.mgdaas.whartonto.ontology.api.PropertyRequest;
import com.mgdaas.whartonto.ontology.api.PropertyUpdateRequest;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import com.mgdaas.whartonto.ontology.model.OntologyProposal;
import com.mgdaas.whartonto.ontology.service.OntologyBranchModelingService;
import com.mgdaas.whartonto.ontology.service.OntologyWorkflowService;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WHONTO-101:分支建模服务契约。
 *
 * MCP 建模写操作必须落到 OPEN 分支的结构化 diff commit,
 * 不得直接写入 main 工作模型表(ontology_object_type 等)。
 */
@SpringBootTest
@ActiveProfiles("test")
class OntologyBranchModelingServiceTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID MAIN_OBJECT_TYPE_ID = UUID.fromString("86000000-0000-0000-0000-0000000000aa");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private OntologyBranchModelingService modelingService;

    @Autowired
    private OntologyWorkflowService workflowService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID branchId;

    @BeforeEach
    void setUp() {
        CurrentUserContext.set(new CurrentUser(ADMIN_ID, "admin", "Admin", "admin@example.com", 0));
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", MAIN_OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, 'branch_model_customer', 'Branch Model Customer', 'ACTIVE', ?)
                """, MAIN_OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("DELETE FROM ontology_branch WHERE project_id = ? AND name LIKE 'test-branch-model-%'",
                PROJECT_ID);
        branchId = workflowService.createBranch(PROJECT_ID,
                new CreateBranchRequest("test-branch-model-" + System.currentTimeMillis(), null)).getId();
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
        jdbcTemplate.update("DELETE FROM ontology_proposal WHERE branch_id = ?", branchId);
        jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", branchId);
        jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", branchId);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", MAIN_OBJECT_TYPE_ID);
        // 清理本测试类直接插入的 main 属性/链接(setUp 每次重建 MAIN_OBJECT_TYPE_ID,无种子属性挂在它下面)
        jdbcTemplate.update("DELETE FROM ontology_property WHERE project_id = ? AND object_type_id = ?",
                PROJECT_ID, MAIN_OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_link_type WHERE project_id = ? AND code LIKE 'main\\_%' ESCAPE '\\'",
                PROJECT_ID);
        jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ?", PROJECT_ID);
    }

    @Test
    void createObjectTypeWritesCommitInsteadOfWorkingModel() throws Exception {
        var result = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "contract", "合同", "合同主体", null));
        UUID createdId = result.entityId();

        // main 工作模型表不得出现新类型
        Integer mainRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'contract'",
                Integer.class, PROJECT_ID);
        assertThat(mainRows).isZero();

        // 分支上产生一个 commit,diff 为 object.create 且 after.id 即返回 id
        assertThat(result.commit().getCommitNo()).isEqualTo(1);
        OntologyCommit commit = singleCommit();
        assertThat(commit.getTitle()).contains("合同");
        JsonNode change = MAPPER.readTree(commit.getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("object.create");
        assertThat(change.path("entityId").asText()).isEqualTo(createdId.toString());
        assertThat(change.path("after").path("code").asText()).isEqualTo("contract");
        assertThat(change.path("after").path("name").asText()).isEqualTo("合同");
        assertThat(change.path("after").path("id").asText()).isEqualTo(createdId.toString());
        assertThat(change.path("after").path("status").asText()).isEqualTo("DRAFT");
    }

    @Test
    void updateObjectTypeRecordsObjectUpdateChange() throws Exception {
        modelingService.updateObjectType(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID, new ObjectTypeRequest(
                "branch_model_customer", "企业客户", null, null));

        JsonNode change = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("object.update");
        assertThat(change.path("entityId").asText()).isEqualTo(MAIN_OBJECT_TYPE_ID.toString());
        // main 工作模型表保持原值
        String mainName = jdbcTemplate.queryForObject(
                "SELECT name FROM ontology_object_type WHERE id = ?", String.class, MAIN_OBJECT_TYPE_ID);
        assertThat(mainName).isEqualTo("Branch Model Customer");
    }

    @Test
    void createPropertyWritesPropertyCreateChange() throws Exception {
        var result = modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID, new PropertyRequest(
                "credit_level", "信用等级", "enum", false, "{\"values\":[\"A\",\"B\"]}", null, 1));

        Integer mainRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_property WHERE object_type_id = ? AND code = 'credit_level'",
                Integer.class, MAIN_OBJECT_TYPE_ID);
        assertThat(mainRows).isZero();

        JsonNode change = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("property.create");
        assertThat(change.path("entityId").asText()).isEqualTo(result.entityId().toString());
        assertThat(change.path("after").path("objectTypeId").asText()).isEqualTo(MAIN_OBJECT_TYPE_ID.toString());
        assertThat(change.path("after").path("dataType").asText()).isEqualTo("enum");
        assertThat(change.path("after").path("ruleJson").asText()).contains("enumValues");
    }

    @Test
    void createLinkTypeWritesLinkCreateChange() throws Exception {
        var result = modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "customer_contract", "客户-合同", null, MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID,
                "ONE_TO_MANY", null));

        Integer mainRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_link_type WHERE project_id = ? AND code = 'customer_contract'",
                Integer.class, PROJECT_ID);
        assertThat(mainRows).isZero();

        JsonNode change = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("link.create");
        assertThat(change.path("entityId").asText()).isEqualTo(result.entityId().toString());
        assertThat(change.path("after").path("sourceObjectTypeId").asText()).isEqualTo(MAIN_OBJECT_TYPE_ID.toString());
        assertThat(change.path("after").path("cardinality").asText()).isEqualTo("ONE_TO_MANY");
    }

    @Test
    void rejectsWhenBranchMissingOrNotOpen() {
        UUID missingBranch = UUID.fromString("00000000-0000-0000-0000-00000000dead");
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, missingBranch,
                new ObjectTypeRequest("contract", "合同", null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_BRANCH_NOT_FOUND"));

        jdbcTemplate.update("UPDATE ontology_branch SET status = 'SUBMITTED' WHERE id = ?", branchId);
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId,
                new ObjectTypeRequest("contract", "合同", null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_BRANCH_NOT_OPEN"));
        jdbcTemplate.update("UPDATE ontology_branch SET status = 'OPEN' WHERE id = ?", branchId);
    }

    @Test
    void validatesCodesAndDataTypesBeforeCommitting() {
        // 对象编码与 main 现有编码冲突 -> 提交前拒绝
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId,
                new ObjectTypeRequest("branch_model_customer", "重复编码", null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS"));

        // 非法 dataType -> 拒绝
        assertThatThrownBy(() -> modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new PropertyRequest("bad_prop", "坏属性", "bitmap", false, null, null, 0)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_INVALID_DATA_TYPE"));

        // 非法 cardinality -> 拒绝
        assertThatThrownBy(() -> modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "bad_link", "坏链接", null, MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID, "MANY_TO_LOTS", null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_INVALID_CARDINALITY"));

        // 校验失败时不得留下 commit
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updateObjectTypeRejectsUnknownTarget() {
        UUID unknown = UUID.fromString("00000000-0000-0000-0000-00000000beef");
        assertThatThrownBy(() -> modelingService.updateObjectType(PROJECT_ID, branchId, unknown,
                new ObjectTypeRequest("whatever", "任意", null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND"));
    }

    @Test
    void updateObjectTypeRejectsPrimaryKeyPropertyThatDoesNotExist() {
        // 场景同 QA 实测:把主键指向不存在的属性必须提交前拒绝
        UUID optionalProp = insertMainProperty("risk_level", "风险等级");
        assertThatThrownBy(() -> modelingService.updateObjectType(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new ObjectTypeRequest("branch_model_customer", "企业客户", null, "missing_prop")))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updateObjectTypeRejectsPrimaryKeyPropertyThatIsNotRequired() {
        // 弱主键(required=false)会让物化去重与映射 KEY 角色失效 -> 拒绝
        UUID optionalProp = insertMainProperty("risk_level", "风险等级");
        assertThatThrownBy(() -> modelingService.updateObjectType(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new ObjectTypeRequest("branch_model_customer", "企业客户", null, "risk_level")))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID");
                    assertThat(e.getMessage()).contains("risk_level");
                });
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updateObjectTypeAcceptsRequiredPrimaryKeyProperty() throws Exception {
        UUID requiredProp = insertRequiredMainProperty("loan_no", "贷款号");
        modelingService.updateObjectType(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID, new ObjectTypeRequest(
                "branch_model_customer", "企业客户", null, "loan_no"));

        JsonNode change = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("after").path("primaryKeyProperty").asText()).isEqualTo("loan_no");
    }

    @Test
    void updateObjectTypeAcceptsBranchCreatedRequiredPrimaryKeyProperty() throws Exception {
        // 同一分支内先建对象、建 required 属性,再把属性设为主键:合法建模序列
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "loan", "贷款", null, null));
        modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("risk_level", "风险等级", "enum", true, "{\"enumValues\":[\"A\"]}", null, null));
        modelingService.updateObjectType(PROJECT_ID, branchId, type.entityId(), new ObjectTypeRequest(
                "loan", "贷款", null, "risk_level"));

        JsonNode change = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("after").path("primaryKeyProperty").asText()).isEqualTo("risk_level");
    }

    @Test
    void updateObjectTypeRejectsBranchCreatedOptionalPrimaryKeyProperty() {
        // QA 实测场景:分支上先建非必填枚举属性,再把主键切到它 -> 提交前拒绝
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "loan", "贷款", null, null));
        modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("risk_level", "风险等级", "enum", false, "{\"enumValues\":[\"A\"]}", null, null));
        assertThatThrownBy(() -> modelingService.updateObjectType(PROJECT_ID, branchId, type.entityId(),
                new ObjectTypeRequest("loan", "贷款", null, "risk_level")))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID"));
        // 前两个建模 commit 保留,失败的 update 不产生 commit
        assertThat(listCommits()).hasSize(2);
    }

    @Test
    void updateObjectTypeAllowsClearingPrimaryKey() throws Exception {
        jdbcTemplate.update(
                "UPDATE ontology_object_type SET primary_key_property = 'pk_to_clear' WHERE id = ?",
                MAIN_OBJECT_TYPE_ID);
        modelingService.updateObjectType(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID, new ObjectTypeRequest(
                "branch_model_customer", "企业客户", null, null));

        JsonNode change = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("after").has("primaryKeyProperty")).isTrue();
        assertThat(change.path("after").path("primaryKeyProperty").isNull()).isTrue();
    }

    @Test
    void createPropertyAcceptsBranchCreatedObjectType() throws Exception {
        // 同一分支内先建对象,再给该分支实体加属性:分支可见状态 = main ∪ 分支 commits
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "supplier", "供应商", null, null));
        var property = modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("supplier_name", "供应商名称", "string", true, null, null, 1));

        JsonNode change = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("property.create");
        assertThat(change.path("after").path("objectTypeId").asText()).isEqualTo(type.entityId().toString());
        assertThat(property.commit().getCommitNo()).isEqualTo(2);
    }

    @Test
    void createLinkTypeAcceptsBranchCreatedEndpoint() throws Exception {
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "supplier", "供应商", null, null));
        var link = modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "supplier_supply_order", "供应商供应订单", null,
                type.entityId(), MAIN_OBJECT_TYPE_ID, "MANY_TO_MANY", null));

        JsonNode change = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("link.create");
        assertThat(change.path("after").path("sourceObjectTypeId").asText()).isEqualTo(type.entityId().toString());
        assertThat(link.commit().getCommitNo()).isEqualTo(2);
    }

    @Test
    void updateObjectTypeAcceptsBranchCreatedTarget() throws Exception {
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "supplier", "供应商", null, null));
        modelingService.updateObjectType(PROJECT_ID, branchId, type.entityId(), new ObjectTypeRequest(
                "supplier", "供应商（已更新）", null, null));

        JsonNode change = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(change.path("type").asText()).isEqualTo("object.update");
        assertThat(change.path("entityId").asText()).isEqualTo(type.entityId().toString());
        assertThat(change.path("before").path("name").asText()).isEqualTo("供应商");
        assertThat(change.path("after").path("name").asText()).isEqualTo("供应商（已更新）");
    }

    @Test
    void rejectsDuplicateCodesAgainstBranchCreatedEntities() {
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "supplier", "供应商", null, null));

        // 对象编码与分支已建实体冲突
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId,
                new ObjectTypeRequest("supplier", "重复", null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS"));

        modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "supplier_supply_order", "供应", null, type.entityId(), MAIN_OBJECT_TYPE_ID, "MANY_TO_MANY", null));
        // 链接编码与分支已建链接冲突
        assertThatThrownBy(() -> modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "supplier_supply_order", "重复链接", null, type.entityId(), MAIN_OBJECT_TYPE_ID, "MANY_TO_MANY", null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_LINK_TYPE_CODE_EXISTS"));

        // 属性编码与分支已建属性冲突
        modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("supplier_name", "名称", "string", false, null, null, 1));
        assertThatThrownBy(() -> modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("supplier_name", "重复属性", "string", false, null, null, 2)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PROPERTY_CODE_EXISTS"));
    }

    @Test
    void rejectsLinkCodeConflictingWithMain() {
        // main 已有链接 code:分支建同 code 链接必须拒绝(原实现只查分支链接,漏 main)
        insertMainLink("main_supply_link", MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID);
        assertThatThrownBy(() -> modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "main_supply_link", "冲突链接", null, MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID,
                "MANY_TO_MANY", null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_LINK_TYPE_CODE_EXISTS"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void createObjectTypeWithInlinePropertiesWritesSingleCommit() throws Exception {
        var result = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                        "invoice", "发票", null, "invoice_no"),
                List.of(
                        new PropertyRequest("invoice_no", "发票号", "string", true, null, null, null),
                        new PropertyRequest("amount", "金额", "number", false, null, null, null)));

        // 单 commit:object.create + 两个 property.create
        OntologyCommit commit = singleCommit();
        JsonNode changes = MAPPER.readTree(commit.getDiffJson()).path("changes");
        assertThat(changes.size()).isEqualTo(3);
        assertThat(changes.get(0).path("type").asText()).isEqualTo("object.create");
        assertThat(changes.get(0).path("after").path("primaryKeyProperty").asText()).isEqualTo("invoice_no");
        assertThat(changes.get(1).path("type").asText()).isEqualTo("property.create");
        assertThat(changes.get(1).path("after").path("sortOrder").asInt()).isEqualTo(10);
        assertThat(changes.get(2).path("type").asText()).isEqualTo("property.create");
        assertThat(changes.get(2).path("after").path("sortOrder").asInt()).isEqualTo(20);
        assertThat(commit.getTitle()).contains("2 属性");

        // 返回 propertyIds 与 diff 一致;main 不得出现
        assertThat(result.propertyIds()).hasSize(2);
        Integer mainTypes = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'invoice'",
                Integer.class, PROJECT_ID);
        assertThat(mainTypes).isZero();
        Integer mainProps = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_property WHERE code = 'invoice_no'",
                Integer.class);
        assertThat(mainProps).isZero();
    }

    @Test
    void createObjectTypeRejectsPrimaryKeyNotInInlineProperties() {
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                        "invoice2", "发票2", null, "missing_code"),
                List.of(new PropertyRequest("invoice_no", "发票号", "string", true, null, null, null))))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void createObjectTypeRejectsOptionalInlinePrimaryKeyProperty() {
        // 内联建属性时把主键指到 required=false 的属性 -> 与 update 同一约束,提交前拒绝
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                        "invoice4", "发票4", null, "risk_level"),
                List.of(new PropertyRequest("risk_level", "风险等级", "enum", false,
                        "{\"enumValues\":[\"A\"]}", null, null))))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID");
                    assertThat(e.getMessage()).contains("risk_level");
                });
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void createObjectTypeRejectsDuplicateInlinePropertyCodes() {
        assertThatThrownBy(() -> modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                        "invoice3", "发票3", null, null),
                List.of(
                        new PropertyRequest("dup", "重复1", "string", false, null, null, null),
                        new PropertyRequest("dup", "重复2", "string", false, null, null, null))))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PROPERTY_CODE_EXISTS"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updatePropertyWritesMergedFullAfter() throws Exception {
        UUID mainPropertyId = insertMainProperty("credit_no", "Credit No");
        modelingService.updateProperty(PROJECT_ID, branchId, mainPropertyId, new PropertyUpdateRequest(
                null, "信用证号", null, null, null, null, null));

        JsonNode changeNode = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(changeNode.path("type").asText()).isEqualTo("property.update");
        assertThat(changeNode.path("entityId").asText()).isEqualTo(mainPropertyId.toString());
        // before 为全量快照;after 为合并后的全量(before + 补丁覆盖),
        // 保证 last-wins 去重时最后一次 after 是前序变更的超集
        assertThat(changeNode.path("before").path("code").asText()).isEqualTo("credit_no");
        assertThat(changeNode.path("after").path("name").asText()).isEqualTo("信用证号");
        assertThat(changeNode.path("after").path("code").asText()).isEqualTo("credit_no");
        assertThat(changeNode.path("after").path("dataType").asText()).isEqualTo("string");
        assertThat(changeNode.path("after").path("required").asBoolean()).isFalse();
        assertThat(changeNode.path("after").path("sortOrder").asInt()).isEqualTo(90);
        // main 保持原值
        String mainName = jdbcTemplate.queryForObject(
                "SELECT name FROM ontology_property WHERE id = ?", String.class, mainPropertyId);
        assertThat(mainName).isEqualTo("Credit No");
    }

    @Test
    void updatePropertyRejectsEmptyPatchAndUnknownTarget() {
        UUID mainPropertyId = insertMainProperty("credit_no2", "Credit No 2");
        assertThatThrownBy(() -> modelingService.updateProperty(PROJECT_ID, branchId, mainPropertyId,
                new PropertyUpdateRequest(null, null, null, null, null, null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("MCP_ARGUMENT_REQUIRED"));

        assertThatThrownBy(() -> modelingService.updateProperty(PROJECT_ID, branchId,
                UUID.fromString("00000000-0000-0000-0000-00000000beef"),
                new PropertyUpdateRequest(null, "改名", null, null, null, null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PROPERTY_NOT_FOUND"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updatePropertyAcceptsBranchCreatedProperty() throws Exception {
        var created = modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new PropertyRequest("branch_only", "仅分支", "string", false, null, null, null));
        modelingService.updateProperty(PROJECT_ID, branchId, created.entityId(), new PropertyUpdateRequest(
                null, null, null, true, null, null, 99));

        JsonNode changeNode = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(changeNode.path("type").asText()).isEqualTo("property.update");
        assertThat(changeNode.path("before").path("required").asBoolean()).isFalse();
        assertThat(changeNode.path("after").path("required").asBoolean()).isTrue();
        assertThat(changeNode.path("after").path("sortOrder").asInt()).isEqualTo(99);
    }

    @Test
    void twoUpdatesAcrossCommitsAggregateBothFields() throws Exception {
        // 回归:changeId 按实体+操作稳定,aggregateDiff 去重只保留最后一次出现;
        // after 若是部分图,commit 1 的字段会被 commit 2 静默抹掉
        UUID propertyId = insertMainProperty("credit_no", "Credit No");
        modelingService.updateProperty(PROJECT_ID, branchId, propertyId, new PropertyUpdateRequest(
                null, "X", null, null, null, null, null));
        modelingService.updateProperty(PROJECT_ID, branchId, propertyId, new PropertyUpdateRequest(
                null, null, null, null, null, null, 99));

        OntologyProposal proposal = workflowService.createMergeProposal(
                PROJECT_ID, branchId, new CreateBranchProposalRequest("t", null));

        JsonNode changes = MAPPER.readTree(proposal.getDiffJson()).path("changes");
        JsonNode update = null;
        int updateCount = 0;
        for (JsonNode change : changes) {
            if ("property.update".equals(change.path("type").asText())) {
                update = change;
                updateCount++;
            }
        }
        assertThat(updateCount).isEqualTo(1);
        assertThat(update).isNotNull();
        assertThat(update.path("after").path("name").asText()).isEqualTo("X");
        assertThat(update.path("after").path("sortOrder").asInt()).isEqualTo(99);
    }

    @Test
    void deletePropertyRejectsPrimaryKeyProperty() {
        // main 对象类型把该属性声明为主键 -> 删除会让 primaryKeyProperty 悬空,必须在提交前拒绝
        UUID pkPropertyId = insertMainProperty("pk_code", "主键属性");
        jdbcTemplate.update(
                "UPDATE ontology_object_type SET primary_key_property = 'pk_code' WHERE id = ?",
                MAIN_OBJECT_TYPE_ID);

        assertThatThrownBy(() -> modelingService.deleteProperty(PROJECT_ID, branchId, pkPropertyId))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void updatePropertyRejectsRenamingPrimaryKeyProperty() {
        // 主键属性改 code 同样会让 primaryKeyProperty 悬空 -> 拒绝
        UUID pkPropertyId = insertMainProperty("pk_code", "主键属性");
        jdbcTemplate.update(
                "UPDATE ontology_object_type SET primary_key_property = 'pk_code' WHERE id = ?",
                MAIN_OBJECT_TYPE_ID);

        assertThatThrownBy(() -> modelingService.updateProperty(PROJECT_ID, branchId, pkPropertyId,
                new PropertyUpdateRequest("renamed_pk", null, null, null, null, null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_PRIMARY_KEY_INVALID"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void deletePropertyBeforeCarriesSnapshot() throws Exception {
        UUID mainPropertyId = insertMainProperty("gone_no", "Gone No");
        modelingService.deleteProperty(PROJECT_ID, branchId, mainPropertyId);

        JsonNode changeNode = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(changeNode.path("type").asText()).isEqualTo("property.delete");
        assertThat(changeNode.path("entityId").asText()).isEqualTo(mainPropertyId.toString());
        assertThat(changeNode.path("before").path("code").asText()).isEqualTo("gone_no");
        assertThat(changeNode.path("after").isNull()).isTrue();
        // main 行仍在(发布时才物理删除)
        Integer mainRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_property WHERE id = ?", Integer.class, mainPropertyId);
        assertThat(mainRows).isEqualTo(1);
    }

    @Test
    void deleteThenRecreateSamePropertyCodeSucceeds() throws Exception {
        var first = modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new PropertyRequest("reg_no", "注册号", "string", false, null, null, 10));
        modelingService.deleteProperty(PROJECT_ID, branchId, first.entityId());
        var second = modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new PropertyRequest("reg_no", "注册号(重建)", "string", false, null, null, null));

        assertThat(second.commit().getCommitNo()).isEqualTo(3);
        JsonNode changeNode = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(changeNode.path("type").asText()).isEqualTo("property.create");
        // main 无属性 + 分支已删 1 个 -> 重建缺省 sortOrder = 10
        assertThat(changeNode.path("after").path("sortOrder").asInt()).isEqualTo(10);
    }

    @Test
    void deleteMainPropertyThenRecreateSameCodeSucceeds() {
        UUID mainPropertyId = insertMainProperty("main_reg_no", "Main Reg No");
        modelingService.deleteProperty(PROJECT_ID, branchId, mainPropertyId);
        var recreated = modelingService.createProperty(PROJECT_ID, branchId, MAIN_OBJECT_TYPE_ID,
                new PropertyRequest("main_reg_no", "重建", "string", false, null, null, null));
        assertThat(recreated.commit().getCommitNo()).isEqualTo(2);
    }

    @Test
    void updateLinkTypeWritesMergedFullAfter() throws Exception {
        insertMainLink("main_supply_link", MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID);
        UUID linkId = linkIdByCode("main_supply_link");
        modelingService.updateLinkType(PROJECT_ID, branchId, linkId, new LinkTypeUpdateRequest(
                null, "供应关系(改名)", null, null, null, "ONE_TO_MANY", null));

        JsonNode changeNode = MAPPER.readTree(singleCommit().getDiffJson()).path("changes").get(0);
        assertThat(changeNode.path("type").asText()).isEqualTo("link.update");
        // after 为合并后的全量:补丁字段 + 未改字段保留 before 值
        assertThat(changeNode.path("after").path("name").asText()).isEqualTo("供应关系(改名)");
        assertThat(changeNode.path("after").path("cardinality").asText()).isEqualTo("ONE_TO_MANY");
        assertThat(changeNode.path("after").path("code").asText()).isEqualTo("main_supply_link");
        assertThat(changeNode.path("after").path("sourceObjectTypeId").asText())
                .isEqualTo(MAIN_OBJECT_TYPE_ID.toString());
        assertThat(changeNode.path("after").path("targetObjectTypeId").asText())
                .isEqualTo(MAIN_OBJECT_TYPE_ID.toString());
    }

    @Test
    void updateLinkTypeValidatesCardinalityAndEndpoints() {
        insertMainLink("main_supply_link2", MAIN_OBJECT_TYPE_ID, MAIN_OBJECT_TYPE_ID);
        UUID linkId = linkIdByCode("main_supply_link2");
        assertThatThrownBy(() -> modelingService.updateLinkType(PROJECT_ID, branchId, linkId,
                new LinkTypeUpdateRequest(null, null, null, null, null, "MANY_TO_LOTS", null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_INVALID_CARDINALITY"));

        assertThatThrownBy(() -> modelingService.updateLinkType(PROJECT_ID, branchId, linkId,
                new LinkTypeUpdateRequest(null, null, null,
                        UUID.fromString("00000000-0000-0000-0000-00000000beef"), null, null, null)))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND"));
        assertThat(listCommits()).isEmpty();
    }

    @Test
    void deleteLinkTypeAndObjectTypeSucceed() throws Exception {
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "temp_entity", "临时实体", null, null));
        var link = modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "temp_link", "临时链接", null, type.entityId(), MAIN_OBJECT_TYPE_ID, "MANY_TO_MANY", null));

        modelingService.deleteLinkType(PROJECT_ID, branchId, link.entityId());
        JsonNode linkDelete = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(linkDelete.path("type").asText()).isEqualTo("link.delete");
        assertThat(linkDelete.path("before").path("code").asText()).isEqualTo("temp_link");

        // 链接已删,对象无属性无链接 -> 可删
        modelingService.deleteObjectType(PROJECT_ID, branchId, type.entityId());
        JsonNode objectDelete = MAPPER.readTree(latestCommit().getDiffJson()).path("changes").get(0);
        assertThat(objectDelete.path("type").asText()).isEqualTo("object.delete");
        assertThat(objectDelete.path("before").path("code").asText()).isEqualTo("temp_entity");
    }

    @Test
    void deleteObjectTypeRejectedWhileInUse() {
        var type = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "in_use_entity", "占用实体", null, null));
        modelingService.createProperty(PROJECT_ID, branchId, type.entityId(),
                new PropertyRequest("some_prop", "属性", "string", false, null, null, null));

        assertThatThrownBy(() -> modelingService.deleteObjectType(PROJECT_ID, branchId, type.entityId()))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_IN_USE"));

        var other = modelingService.createObjectType(PROJECT_ID, branchId, new ObjectTypeRequest(
                "linked_entity", "被链实体", null, null));
        modelingService.createLinkType(PROJECT_ID, branchId, new LinkTypeRequest(
                "in_use_link", "占用链接", null, other.entityId(), type.entityId(), "MANY_TO_MANY", null));
        assertThatThrownBy(() -> modelingService.deleteObjectType(PROJECT_ID, branchId, type.entityId()))
                .isInstanceOfSatisfying(AppException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_IN_USE"));
        assertThat(listCommits()).hasSize(4);
    }

    private UUID insertMainProperty(String code, String name) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (?, ?, ?, ?, ?, 'string', false, 90)
                """, id, PROJECT_ID, MAIN_OBJECT_TYPE_ID, code, name);
        return id;
    }

    private UUID insertRequiredMainProperty(String code, String name) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (?, ?, ?, ?, ?, 'string', true, 90)
                """, id, PROJECT_ID, MAIN_OBJECT_TYPE_ID, code, name);
        return id;
    }

    private void insertMainLink(String code, UUID sourceId, UUID targetId) {
        jdbcTemplate.update("""
                INSERT INTO ontology_link_type (id, project_id, code, name, source_object_type_id, target_object_type_id, cardinality)
                VALUES (?, ?, ?, ?, ?, ?, 'MANY_TO_MANY')
                """, UUID.randomUUID(), PROJECT_ID, code, code, sourceId, targetId);
    }

    private UUID linkIdByCode(String code) {
        return UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT id FROM ontology_link_type WHERE project_id = ? AND code = ?",
                String.class, PROJECT_ID, code));
    }

    private OntologyCommit singleCommit() {
        List<OntologyCommit> commits = listCommits();
        assertThat(commits).hasSize(1);
        return commits.getFirst();
    }

    private OntologyCommit latestCommit() {
        List<OntologyCommit> commits = listCommits();
        assertThat(commits).isNotEmpty();
        return commits.getLast();
    }

    private List<OntologyCommit> listCommits() {
        return workflowService.listCommits(PROJECT_ID, branchId);
    }
}
