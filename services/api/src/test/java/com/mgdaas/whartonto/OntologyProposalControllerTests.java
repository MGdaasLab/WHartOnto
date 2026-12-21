package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyProposalControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String EMPTY_PROJECT_ID = "10000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void canSubmitApprovePublishProposalAndReadLatestVersion() throws Exception {
        String objectTypeId = createObjectType("proposal_customer", "提案客户");
        String proposalId = createProposal("客户本体发布", "{\"changes\":[{\"type\":\"objectType\",\"id\":\"" + objectTypeId + "\"}]}");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionNo").isNumber())
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("proposal_customer")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/versions/latest", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionNo").isNumber());
    }

    @Test
    void rejectInvalidProposalStateTransition() throws Exception {
        String proposalId = createProposal("非法流转测试", "{}");
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_PROPOSAL_INVALID_STATUS"));
    }

    @Test
    void canCreateBranchAndListBranches() throws Exception {
        String branchId = createBranch(EMPTY_PROJECT_ID, "feature/contract-model");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/branches", EMPTY_PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(branchId))
                .andExpect(jsonPath("$.data[0].name").value("feature/contract-model"))
                .andExpect(jsonPath("$.data[0].baseVersionNo").value(0))
                .andExpect(jsonPath("$.data[0].status").value("OPEN"));
    }

    @Test
    void canCommitStructuredDiffToOpenBranch() throws Exception {
        String branchId = createBranch("feature/commit-contract");

        String commitId = createCommit(branchId, "新增合同节点", "{\"changes\":[{\"type\":\"object.create\",\"entityId\":\"00000000-0000-0000-0000-000000000101\",\"entityName\":\"合同\",\"before\":null,\"after\":{\"id\":\"00000000-0000-0000-0000-000000000101\",\"code\":\"contract\",\"name\":\"合同\",\"description\":\"合同对象\",\"primaryKeyProperty\":\"id\"},\"summary\":\"新增对象：合同\"}]}");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(commitId))
                .andExpect(jsonPath("$.data[0].commitNo").value(1))
                .andExpect(jsonPath("$.data[0].title").value("新增合同节点"))
                .andExpect(jsonPath("$.data[0].diffJson", containsString("object.create")));
    }

    @Test
    void rejectsEmptyCommitDiff() throws Exception {
        String branchId = createBranch("feature/empty-diff");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"空提交\",\"description\":\"空\",\"diffJson\":\"{\\\"changes\\\":[]}\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_COMMIT_DIFF_EMPTY"));
    }

    @Test
    void branchProposalCanBeSubmittedApprovedAndPublishedToMain() throws Exception {
        String branchId = createBranch("feature/publish-contract");
        createCommit(branchId, "新增合同节点", "{\"changes\":[{\"type\":\"object.create\",\"entityId\":\"00000000-0000-0000-0000-000000000201\",\"entityName\":\"合同\",\"before\":null,\"after\":{\"id\":\"00000000-0000-0000-0000-000000000201\",\"code\":\"contract_publish\",\"name\":\"合同发布\",\"description\":\"合同发布对象\"},\"summary\":\"新增对象：合同发布\"},{\"type\":\"layout.update\",\"entityId\":\"canvas\",\"entityName\":\"画布\",\"before\":null,\"after\":{\"layoutJson\":\"{\\\"nodes\\\":[{\\\"id\\\":\\\"00000000-0000-0000-0000-000000000201\\\",\\\"x\\\":120,\\\"y\\\":160}],\\\"edges\\\":[],\\\"viewport\\\":{\\\"x\\\":0,\\\"y\\\":0,\\\"zoom\\\":1}}\"},\"summary\":\"更新画布布局\"}]}");

        String proposalId = createBranchProposal(branchId, "合并合同发布模型");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.versionNo").isNumber())
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("contract_publish")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/branches/{branchId}", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("MERGED"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/audit-events", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].eventType", hasItems(
                        "ONTOLOGY_BRANCH_CREATED",
                        "ONTOLOGY_COMMIT_CREATED",
                        "ONTOLOGY_MERGE_PROPOSAL_CREATED",
                        "ONTOLOGY_PROPOSAL_SUBMITTED",
                        "ONTOLOGY_PROPOSAL_APPROVED",
                        "ONTOLOGY_VERSION_PUBLISHED"
                )));
    }

    @Test
    void branchProposalPublishesPropertyDiffsIntoLatestSnapshot() throws Exception {
        String branchId = createBranch("feature/property-diffs");
        String objectId = "00000000-0000-0000-0000-000000000701";
        String propertyId = "00000000-0000-0000-0000-000000000702";
        String diffJson = """
                {"changes":[
                  {"type":"object.create","entityId":"%s","entityName":"客户","before":null,"after":{"id":"%s","code":"visual_customer","name":"客户","description":"客户对象","primaryKeyProperty":"customer_name"},"summary":"新增对象：客户"},
                  {"type":"property.create","entityId":"%s","entityName":"客户姓名","before":null,"after":{"id":"%s","objectTypeId":"%s","code":"customer_name","name":"客户姓名","dataType":"string","required":true,"ruleJson":"{}","sourceRef":"crm.customer.name","sortOrder":10},"summary":"新增属性：客户姓名"}
                ]}
                """.formatted(objectId, objectId, propertyId, propertyId, objectId);
        createCommit(branchId, "新增客户属性", diffJson);
        String proposalId = createBranchProposal(branchId, "合并客户属性");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("visual_customer")))
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("customer_name")))
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("crm.customer.name")));

        mockMvc.perform(get("/api/v1/projects/{projectId}/audit-events", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].eventType", hasItems(
                        "ONTOLOGY_OBJECT_TYPE_CREATED",
                        "ONTOLOGY_PROPERTY_CREATED"
                )));
    }

    @Test
    void publishingObjectUpdateWithoutPrimaryKeyPropertyPreservesStoredKey() throws Exception {
        String objectTypeId = createObjectType("preserve_primary_key", "Preserve primary key");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Preserve primary key\",\"before\":null,\"after\":{\"id\":\"%s\",\"code\":\"preserve_primary_key\",\"name\":\"Renamed\"},\"summary\":\"Rename object\"}]}"
                .formatted(objectTypeId, objectTypeId);
        String branchId = createBranch("preserve-primary-key");
        createCommit(branchId, "Preserve omitted primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Preserve omitted primary key");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, objectTypeId)
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.primaryKeyProperty").value("id"));
    }

    @Test
    void publishingObjectUpdateWithNullPrimaryKeyPropertyClearsStoredKey() throws Exception {
        String objectTypeId = createObjectType("clear_primary_key", "Clear primary key");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Clear primary key\",\"before\":null,\"after\":{\"id\":\"%s\",\"code\":\"clear_primary_key\",\"name\":\"Clear primary key\",\"primaryKeyProperty\":null},\"summary\":\"Clear primary key\"}]}"
                .formatted(objectTypeId, objectTypeId);
        String branchId = createBranch("clear-primary-key");
        createCommit(branchId, "Clear explicit primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Clear explicit primary key");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, objectTypeId)
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.primaryKeyProperty").doesNotExist());
    }

    @Test
    void publishingProposalRejectsPrimaryKeyThatDoesNotExistOnObject() throws Exception {
        String objectTypeId = createObjectType("missing_primary_key", "Missing primary key");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Missing primary key\",\"before\":null,\"after\":{\"id\":\"%s\",\"primaryKeyProperty\":\"missing_id\"},\"summary\":\"Set missing primary key\"}]}"
                .formatted(objectTypeId, objectTypeId);
        String branchId = createBranch("missing-primary-key");
        createCommit(branchId, "Set missing primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Set missing primary key");

        submitAndApproveProposal(proposalId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_COMMIT_DIFF_INVALID"))
                .andExpect(jsonPath("$.message").value("Primary key property must belong to the object type"));
    }

    @Test
    void publishingProposalRejectsPrimaryKeyThatExistsOnlyOnAnotherObject() throws Exception {
        String customerObjectTypeId = createObjectType("cross_object_customer", "Cross-object customer");
        String orderObjectTypeId = createObjectType("cross_object_order", "Cross-object order");
        createProperty(orderObjectTypeId, "external_id", "External ID");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Cross-object customer\",\"before\":null,\"after\":{\"id\":\"%s\",\"primaryKeyProperty\":\"external_id\"},\"summary\":\"Set cross-object primary key\"}]}"
                .formatted(customerObjectTypeId, customerObjectTypeId);
        String branchId = createBranch("cross-object-primary-key");
        createCommit(branchId, "Set cross-object primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Set cross-object primary key");

        submitAndApproveProposal(proposalId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_COMMIT_DIFF_INVALID"))
                .andExpect(jsonPath("$.message").value("Primary key property must belong to the object type"));
    }

    @Test
    void publishingValidDiffIgnoresUnrelatedLegacyInvalidPrimaryKey() throws Exception {
        String legacyObjectTypeId = createLegacyObjectType("legacy_invalid_primary_key", "Legacy invalid primary key");
        try {
            String validObjectTypeId = createObjectType("valid_affected_object", "Valid affected object");
            String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Valid affected object\",\"before\":null,\"after\":{\"id\":\"%s\",\"name\":\"Published valid object\"},\"summary\":\"Rename valid object\"}]}"
                    .formatted(validObjectTypeId, validObjectTypeId);
            String branchId = createBranch("ignore-unrelated-legacy-primary-key");
            createCommit(branchId, "Rename valid object", diffJson);
            String proposalId = createBranchProposal(branchId, "Rename valid object");

            submitAndApproveProposal(proposalId);

            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, validObjectTypeId)
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("Published valid object"));
        } finally {
            mockMvc.perform(delete("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, legacyObjectTypeId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void publishingMissingPropertyDeleteIgnoresForgedOwner() throws Exception {
        String legacyObjectTypeId = createLegacyObjectType("forged_delete_owner", "Forged delete owner");
        try {
            String missingPropertyId = "00000000-0000-0000-0000-000000000998";
            String diffJson = "{\"changes\":[{\"type\":\"property.delete\",\"entityId\":\"%s\",\"entityName\":\"Missing property\",\"before\":{\"id\":\"%s\",\"objectTypeId\":\"%s\"},\"after\":null,\"summary\":\"Delete missing property\"}]}"
                    .formatted(missingPropertyId, missingPropertyId, legacyObjectTypeId);
            String branchId = createBranch("ignore-forged-property-owner");
            createCommit(branchId, "Delete missing property", diffJson);
            String proposalId = createBranchProposal(branchId, "Delete missing property");

            submitAndApproveProposal(proposalId);

            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, legacyObjectTypeId)
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.code").value("forged_delete_owner"))
                    .andExpect(jsonPath("$.data.primaryKeyProperty").value("id"));
        } finally {
            mockMvc.perform(delete("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, legacyObjectTypeId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void publishingProposalRejectsPrimaryKeyPropertyThatIsNotRequired() throws Exception {
        // 弱主键(可空属性)兜底拦截:即使分支 commit 绕过建模服务直接落 diff,发布也必须拒绝
        String objectTypeId = createObjectType("optional_primary_key", "Optional primary key");
        createOptionalProperty(objectTypeId, "risk_level", "风险等级");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Optional primary key\",\"before\":null,\"after\":{\"id\":\"%s\",\"primaryKeyProperty\":\"risk_level\"},\"summary\":\"Set optional primary key\"}]}"
                .formatted(objectTypeId, objectTypeId);
        String branchId = createBranch("optional-primary-key");
        createCommit(branchId, "Set optional primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Set optional primary key");

        submitAndApproveProposal(proposalId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_COMMIT_DIFF_INVALID"))
                .andExpect(jsonPath("$.message").value("Primary key property must be required: risk_level"));
    }

    @Test
    void publishingValidRequiredPrimaryKeySucceeds() throws Exception {
        String objectTypeId = createObjectType("valid_required_primary_key", "Valid required primary key");
        createProperty(objectTypeId, "loan_no", "贷款号");
        String diffJson = "{\"changes\":[{\"type\":\"object.update\",\"entityId\":\"%s\",\"entityName\":\"Valid required primary key\",\"before\":null,\"after\":{\"id\":\"%s\",\"primaryKeyProperty\":\"loan_no\"},\"summary\":\"Set valid primary key\"}]}"
                .formatted(objectTypeId, objectTypeId);
        String branchId = createBranch("valid-required-primary-key");
        createCommit(branchId, "Set valid primary key", diffJson);
        String proposalId = createBranchProposal(branchId, "Set valid primary key");

        submitAndApproveProposal(proposalId);

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, objectTypeId)
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.primaryKeyProperty").value("loan_no"));
    }

    @Test
    void branchProposalDeletesLinksBeforeDeletingObjects() throws Exception {
        String sourceId = createObjectType("delete_source_test", "删除源节点");
        String targetId = createObjectType("delete_target_test", "删除目标节点");
        String linkId = createLinkType("delete_source_to_target", "删除测试关系", sourceId, targetId);
        String branchId = createBranch("feature/delete-linked-node");
        String diffJson = """
                {"changes":[
                  {"type":"link.delete","entityId":"%s","entityName":"删除测试关系","before":{"id":"%s"},"after":null,"summary":"删除链接：删除测试关系"},
                  {"type":"object.delete","entityId":"%s","entityName":"删除源节点","before":{"id":"%s"},"after":null,"summary":"删除对象：删除源节点"}
                ]}
                """.formatted(linkId, linkId, sourceId, sourceId);
        createCommit(branchId, "删除带关系节点", diffJson);
        String proposalId = createBranchProposal(branchId, "合并删除节点");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("delete_source_test"))));
    }

    @Test
    void createCommitRejectsDeletingLinkTypeReferencedByLinkMapping() throws Exception {
        String sourceId = createObjectType("blocked_link_src", "受阻链接源");
        String targetId = createObjectType("blocked_link_dst", "受阻链接目标");
        String linkId = createLinkType("blocked_link_rel", "处置-线索", sourceId, targetId);
        UUID linkMappingId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO ontology_link_mapping (id, project_id, mapping_id, link_type_id, source_field_id, direction, referenced_object_type_id, referenced_identity_property_id, orphan_policy) VALUES (?, ?, ?, ?, ?, 'OUTGOING', ?, ?, 'DEFER')",
                linkMappingId, UUID.fromString(PROJECT_ID), UUID.randomUUID(), UUID.fromString(linkId),
                UUID.randomUUID(), UUID.fromString(targetId), UUID.randomUUID()
        );
        try {
            String branchId = createBranch("feature/block-link-delete");
            String diffJson = """
                    {"changes":[
                      {"type":"link.delete","entityId":"%s","entityName":"处置-线索","before":{"id":"%s"},"after":null,"summary":"删除链接：处置-线索"}
                    ]}
                    """.formatted(linkId, linkId);
            String escapedDiff = diffJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"删除被引用链接\",\"description\":\"测试\",\"diffJson\":\"" + escapedDiff + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_LINK_TYPE_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("链接映射")));
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_link_mapping WHERE id = ?", linkMappingId);
        }
    }

    @Test
    void createCommitRejectsDeletingObjectTypeReferencedByRuntimeAndAction() throws Exception {
        String objectId = createObjectType("blocked_obj_node", "受阻对象节点");
        UUID recordId = UUID.randomUUID();
        UUID actionTypeId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, primary_key, base_properties, effective_properties, content_hash, source_version) VALUES (?, ?, ?, ?, 'pk-1', '{}', '{}', '0000000000000000000000000000000000000000000000000000000000000001', ?)",
                recordId, UUID.fromString(PROJECT_ID), UUID.fromString(objectId), UUID.randomUUID(), UUID.randomUUID()
        );
        jdbcTemplate.update(
                "INSERT INTO action_type (id, project_id, code, name, target_object_type_id) VALUES (?, ?, 'blocked_obj_action', '受阻动作', ?)",
                actionTypeId, UUID.fromString(PROJECT_ID), UUID.fromString(objectId)
        );
        try {
            String branchId = createBranch("feature/block-object-delete");
            String diffJson = """
                    {"changes":[
                      {"type":"object.delete","entityId":"%s","entityName":"受阻对象节点","before":{"id":"%s"},"after":null,"summary":"删除对象：受阻对象节点"}
                    ]}
                    """.formatted(objectId, objectId);
            String escapedDiff = diffJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"删除被引用对象\",\"description\":\"测试\",\"diffJson\":\"" + escapedDiff + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("运行态对象数据")))
                    .andExpect(jsonPath("$.message", containsString("动作定义")));
        } finally {
            jdbcTemplate.update("DELETE FROM action_type WHERE id = ?", actionTypeId);
            jdbcTemplate.update("DELETE FROM object_record WHERE id = ?", recordId);
        }
    }

    @Test
    void createCommitRejectsDeletingPropertyReferencedByPropertyEdit() throws Exception {
        String objectId = createObjectType("blocked_prop_obj", "受阻属性对象");
        String propId = createOptionalProperty(objectId, "blocked_field", "受阻属性");
        UUID editId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO object_property_edit (id, project_id, object_id, property_id, property_code, action_run_id, applied_object_version) VALUES (?, ?, ?, ?, 'blocked_field', ?, 1)",
                editId, UUID.fromString(PROJECT_ID), UUID.randomUUID(), UUID.fromString(propId), UUID.randomUUID()
        );
        try {
            String branchId = createBranch("feature/block-property-delete");
            String diffJson = """
                    {"changes":[
                      {"type":"property.delete","entityId":"%s","entityName":"受阻属性","before":{"id":"%s","objectTypeId":"%s"},"after":null,"summary":"删除属性：受阻属性"}
                    ]}
                    """.formatted(propId, propId, objectId);
            String escapedDiff = diffJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"删除被引用属性\",\"description\":\"测试\",\"diffJson\":\"" + escapedDiff + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_PROPERTY_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("属性编辑记录")));
        } finally {
            jdbcTemplate.update("DELETE FROM object_property_edit WHERE id = ?", editId);
        }
    }

    @Test
    void createCommitAllowsDeletingObjectTypeAfterLinkDeletedInEarlierCommit() throws Exception {
        String sourceId = createObjectType("split_delete_src", "分步删除源");
        String targetId = createObjectType("split_delete_dst", "分步删除目标");
        String linkId = createLinkType("split_delete_rel", "分步删除关系", sourceId, targetId);
        String branchId = createBranch("feature/split-delete-node");

        createCommit(branchId, "先删关系", """
                {"changes":[
                  {"type":"link.delete","entityId":"%s","entityName":"分步删除关系","before":{"id":"%s"},"after":null,"summary":"删除链接：分步删除关系"}
                ]}
                """.formatted(linkId, linkId));
        createCommit(branchId, "再删节点", """
                {"changes":[
                  {"type":"object.delete","entityId":"%s","entityName":"分步删除源","before":{"id":"%s"},"after":null,"summary":"删除对象：分步删除源"}
                ]}
                """.formatted(sourceId, sourceId));

        String proposalId = createBranchProposal(branchId, "分步删除提案");
        submitAndApproveProposal(proposalId);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
    }

    @Test
    void proposalCreationSubmissionAndPublishRejectWhenDownstreamAddedLater() throws Exception {
        String objectId = createObjectType("late_ref_obj", "后置引用对象");
        String branchId = createBranch("feature/late-ref-delete");
        String diffJson = """
                {"changes":[
                  {"type":"object.delete","entityId":"%s","entityName":"后置引用对象","before":{"id":"%s"},"after":null,"summary":"删除对象：后置引用对象"}
                ]}
                """.formatted(objectId, objectId);
        createCommit(branchId, "删除无引用节点", diffJson);

        UUID actionTypeId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO action_type (id, project_id, code, name, target_object_type_id) VALUES (?, ?, 'late_ref_action', '后置动作', ?)",
                actionTypeId, UUID.fromString(PROJECT_ID), UUID.fromString(objectId)
        );
        try {
            // 创建合并提案前拦截
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/proposal", PROJECT_ID, branchId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"受阻合并提案\",\"description\":\"测试\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("动作定义")));

            // 移除后允许创建提案，但在提交评审前再次引入引用 -> 提交前拦截
            jdbcTemplate.update("DELETE FROM action_type WHERE id = ?", actionTypeId);
            String proposalId = createBranchProposal(branchId, "后置引用提案");
            jdbcTemplate.update(
                    "INSERT INTO action_type (id, project_id, code, name, target_object_type_id) VALUES (?, ?, 'late_ref_action_2', '后置动作2', ?)",
                    actionTypeId, UUID.fromString(PROJECT_ID), UUID.fromString(objectId)
            );
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("动作定义")));

            // 审批通过后再引入引用 -> 发布阶段兜底拦截，且不误报 ONTOLOGY_COMMIT_DIFF_INVALID
            jdbcTemplate.update("DELETE FROM action_type WHERE id = ?", actionTypeId);
            submitAndApproveProposal(proposalId);
            jdbcTemplate.update(
                    "INSERT INTO action_type (id, project_id, code, name, target_object_type_id) VALUES (?, ?, 'late_ref_action_3', '后置动作3', ?)",
                    actionTypeId, UUID.fromString(PROJECT_ID), UUID.fromString(objectId)
            );
            mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_IN_USE"))
                    .andExpect(jsonPath("$.message", containsString("动作定义")));
        } finally {
            jdbcTemplate.update("DELETE FROM action_type WHERE id = ?", actionTypeId);
        }
    }

    @Test
    void rejectedBranchProposalReopensBranchForEditsAndResubmission() throws Exception {
        String branchId = createBranch("feature/reject-contract");
        createCommit(branchId, "新增驳回节点", "{\"changes\":[{\"type\":\"object.create\",\"entityId\":\"00000000-0000-0000-0000-000000000301\",\"entityName\":\"驳回对象\",\"before\":null,\"after\":{\"id\":\"00000000-0000-0000-0000-000000000301\",\"code\":\"reject_object\",\"name\":\"驳回对象\",\"description\":\"驳回对象\",\"primaryKeyProperty\":\"id\"},\"summary\":\"新增对象：驳回对象\"}]}");
        String proposalId = createBranchProposal(branchId, "驳回分支提案");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/reject", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/branches/{branchId}", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OPEN"));

        createCommit(branchId, "按评审意见补充节点", "{\"changes\":[{\"type\":\"object.create\",\"entityId\":\"00000000-0000-0000-0000-000000000302\",\"entityName\":\"修订对象\",\"before\":null,\"after\":{\"id\":\"00000000-0000-0000-0000-000000000302\",\"code\":\"revised_object\",\"name\":\"修订对象\",\"description\":\"修订对象\",\"primaryKeyProperty\":\"id\"},\"summary\":\"新增对象：修订对象\"}]}");
        String resubmittedProposalId = createBranchProposal(branchId, "重新提交分支提案");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, resubmittedProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.diffJson", containsString("revised_object")));
    }

    @Test
    void outdatedBranchCannotBePublished() throws Exception {
        String branchId = createBranch("feature/outdated-contract");
        createCommit(branchId, "新增过期节点", "{\"changes\":[{\"type\":\"object.create\",\"entityId\":\"00000000-0000-0000-0000-000000000401\",\"entityName\":\"过期对象\",\"before\":null,\"after\":{\"id\":\"00000000-0000-0000-0000-000000000401\",\"code\":\"outdated_object\",\"name\":\"过期对象\",\"description\":\"过期对象\",\"primaryKeyProperty\":\"id\"},\"summary\":\"新增对象：过期对象\"}]}");
        String branchProposalId = createBranchProposal(branchId, "过期分支提案");

        String directProposalId = createProposal("推进主干版本", "{\"changes\":[{\"type\":\"layout.update\",\"entityId\":\"canvas\",\"entityName\":\"画布\",\"before\":null,\"after\":{\"layoutJson\":\"{\\\"nodes\\\":[],\\\"edges\\\":[]}\"},\"summary\":\"更新画布布局\"}]}");
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, directProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, directProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, directProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, branchProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, branchProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, branchProposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_BRANCH_OUTDATED"));
    }

    @Test
    void branchProposalDeduplicatesRepeatedChangeIdsAcrossCommits() throws Exception {
        String branchId = createBranch("feature/dedupe-recommit");
        String objectId = "00000000-0000-0000-0000-000000000801";
        String changeTemplate = """
                {"changes":[
                  {"id":"change-%s","type":"object.create","entityId":"%s","entityName":"去重对象","before":null,"after":{"id":"%s","code":"dedupe_object","name":"去重对象","description":"%s"},"summary":"新增对象：去重对象"}
                ]}
                """;
        createCommit(branchId, "初始化", changeTemplate.formatted(objectId, objectId, objectId, "初始化对象"));
        createCommit(branchId, "修订描述", changeTemplate.formatted(objectId, objectId, objectId, "修订对象"));

        String proposalId = createBranchProposal(branchId, "合并去重模型");

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/publish", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("dedupe_object")))
                .andExpect(jsonPath("$.data.schemaSnapshot", containsString("修订对象")));
    }

    private String createObjectType(String code, String name) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"description\":\"测试对象\",\"primaryKeyProperty\":\"id\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String objectTypeId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
        createProperty(objectTypeId, "id", "ID");
        return objectTypeId;
    }

    private String createLegacyObjectType(String code, String name) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"description\":\"测试对象\",\"primaryKeyProperty\":\"id\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private void createProperty(String objectTypeId, String code, String name) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"dataType\":\"string\",\"required\":true,\"ruleJson\":\"{}\",\"sortOrder\":0}";
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    private String createOptionalProperty(String objectTypeId, String code, String name) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"dataType\":\"string\",\"required\":false,\"ruleJson\":\"{}\",\"sortOrder\":0}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private void submitAndApproveProposal(String proposalId) throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk());
    }

    private String createLinkType(String code, String name, String sourceId, String targetId) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"description\":\"测试关系\",\"sourceObjectTypeId\":\"" + sourceId + "\",\"targetObjectTypeId\":\"" + targetId + "\",\"cardinality\":\"ONE_TO_MANY\",\"ruleJson\":\"{}\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/link-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createProposal(String title, String diffJson) throws Exception {
        String escapedDiff = diffJson.replace("\\", "\\\\").replace("\"", "\\\"");
        String body = "{\"title\":\"" + title + "\",\"description\":\"测试提案\",\"diffJson\":\"" + escapedDiff + "\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createBranch(String name) throws Exception {
        return createBranch(PROJECT_ID, name);
    }

    private String createBranch(String projectId, String name) throws Exception {
        String body = "{\"name\":\"" + name + "\",\"description\":\"测试分支\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches", projectId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value(name))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createCommit(String branchId, String title, String diffJson) throws Exception {
        String escapedDiff = diffJson
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
        String body = "{\"title\":\"" + title + "\",\"description\":\"测试提交\",\"diffJson\":\"" + escapedDiff + "\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/commits", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value(title))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }

    private String createBranchProposal(String branchId, String title) throws Exception {
        String body = "{\"title\":\"" + title + "\",\"description\":\"测试合并提案\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/branches/{branchId}/proposal", PROJECT_ID, branchId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value(title))
                .andExpect(jsonPath("$.data.branchId").value(branchId))
                .andReturn()
                .getResponse()
                .getContentAsString();
        return response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
    }
}
