package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void canCreateObjectTypePropertyLinkAndCanvasLayout() throws Exception {
        String customerId = createObjectType("customer_test", "测试客户");
        String orderId = createObjectType("order_test", "测试订单");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(2)));

        String propertyBody = """
                {"code":"customer_id","name":"客户编号","dataType":"string","required":true,"ruleJson":"{}","sourceRef":"crm.customer.id","sortOrder":10}
                """;
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, customerId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(propertyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("customer_id"));

        String linkBody = """
                {"code":"customer_has_order","name":"客户拥有订单","description":"测试关系","sourceObjectTypeId":"%s","targetObjectTypeId":"%s","cardinality":"ONE_TO_MANY","ruleJson":"{}"}
                """.formatted(customerId, orderId);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/link-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(linkBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("customer_has_order"));

        String layoutBody = objectMapper.writeValueAsString(Map.of(
                "layoutJson",
                "{\"nodes\":[{\"id\":\"customer_test\"}],\"edges\":[],\"viewport\":{\"x\":0,\"y\":0,\"zoom\":1}}"
        ));
        mockMvc.perform(put("/api/v1/projects/{projectId}/ontology/canvas-layout", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(layoutBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layoutJson").exists());
    }

    @Test
    void rejectsDuplicateObjectTypeCode() throws Exception {
        createObjectType("duplicate_test", "重复测试");
        String body = "{\"code\":\"duplicate_test\",\"name\":\"重复测试2\",\"description\":\"\",\"primaryKeyProperty\":\"id\"}";
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS"));
    }

    @Test
    void preventsDeletingObjectTypeInUse() throws Exception {
        String objectTypeId = createObjectType("in_use_test", "被使用对象");
        String propertyBody = "{\"code\":\"id\",\"name\":\"编号\",\"dataType\":\"string\",\"required\":true,\"ruleJson\":\"{}\",\"sortOrder\":1}";
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(propertyBody))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_OBJECT_TYPE_IN_USE"));
    }

    @Test
    void preventsDirectDeletingLinkTypeWhenReferencedByObjectLink() throws Exception {
        String sourceId = createObjectType("direct_del_src", "直接删除源");
        String targetId = createObjectType("direct_del_dst", "直接删除目标");
        String linkResponse = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/link-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"direct_del_rel\",\"name\":\"直接删除关系\",\"sourceObjectTypeId\":\"" + sourceId + "\",\"targetObjectTypeId\":\"" + targetId + "\",\"cardinality\":\"ONE_TO_MANY\",\"ruleJson\":\"{}\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String linkId = objectMapper.readTree(linkResponse).path("data").path("id").asText();
        UUID objectLinkId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO object_link (id, project_id, link_type_id, source_object_id, target_object_id, link_mapping_id, source_version) VALUES (?, ?, ?, ?, ?, ?, ?)",
                objectLinkId, UUID.fromString(PROJECT_ID), UUID.fromString(linkId),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()
        );
        try {
            mockMvc.perform(delete("/api/v1/projects/{projectId}/ontology/link-types/{linkTypeId}", PROJECT_ID, linkId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("ONTOLOGY_LINK_TYPE_IN_USE"));
        } finally {
            jdbcTemplate.update("DELETE FROM object_link WHERE id = ?", objectLinkId);
        }
    }

    @Test
    void normalizesLegacyValuesKeyToEnumValuesForEnumProperties() throws Exception {
        String objectTypeId = createObjectType("enum_key_test", "枚举键名测试");
        String propertyBody = "{\"code\":\"status\",\"name\":\"状态\",\"dataType\":\"enum\",\"required\":false,"
                + "\"ruleJson\":\"{\\\"values\\\":[\\\"待审\\\",\\\"已审\\\"]}\",\"sortOrder\":1}";
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(propertyBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataType").value("enum"))
                .andExpect(jsonPath("$.data.ruleJson").value("{\"enumValues\":[\"待审\",\"已审\"]}"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties", PROJECT_ID, objectTypeId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].ruleJson").value("{\"enumValues\":[\"待审\",\"已审\"]}"));
    }

    private String createObjectType(String code, String name) throws Exception {
        String body = "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"description\":\"测试对象\",\"primaryKeyProperty\":\"id\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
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
}
