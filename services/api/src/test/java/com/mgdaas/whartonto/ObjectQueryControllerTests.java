package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ObjectQueryControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OTHER_PROJECT_ID = "10000000-0000-0000-0000-000000000002";
    private static final String OBJECT_TYPE_ID = "86000000-0000-0000-0000-000000000001";
    private static final String ONTOLOGY_VERSION_ID = "86000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        deleteFixtures();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'query_customer', 'Query Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, OBJECT_TYPE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'name', 'Name', 'string', false, 1),
                       (RANDOM_UUID(), ?, ?, 'rank', 'Rank', 'integer', false, 2)
                """, PROJECT_ID, OBJECT_TYPE_ID, PROJECT_ID, OBJECT_TYPE_ID);
        insertObject("b", "{\"name\":\"Beta\",\"rank\":2}", 2);
        insertObject("a", "{\"name\":\"Alpha\",\"rank\":1}", 1);
        insertObject("a/b ?", "{\"name\":\"Special\",\"rank\":3}", 3);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void analystListsObjectsInDeterministicPagesAndReadsOpaqueKeyDetail() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        String page = mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .param("page", "0")
                        .param("size", "2")
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("a"))
                .andExpect(jsonPath("$.data.items[1].primaryKey").value("a/b ?"))
                .andExpect(jsonPath("$.data.items[0].properties.name").value("Alpha"))
                .andReturn().getResponse().getContentAsString();
        String objectKey = JsonPath.read(page, "$.data.items[1].objectKey");
        assertThat(objectKey).doesNotContain("/", "?", "=");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                objectKey
                        )
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.primaryKey").value("a/b ?"))
                .andExpect(jsonPath("$.data.properties.rank").value(3));
    }

    @Test
    void softDeletedObjectsAreHiddenFromListAndDetailQueries() throws Exception {
        jdbcTemplate.update(
                "UPDATE object_record SET deleted_at = now() WHERE object_type_id = ? AND primary_key = 'b'",
                OBJECT_TYPE_ID
        );
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "Yg"
                        )
                        .cookie(token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_RECORD_NOT_FOUND"));
    }

    @Test
    void returnsCurrentPropertyContributionLineage() throws Exception {
        String objectId = jdbcTemplate.queryForObject(
                "SELECT CAST(id AS VARCHAR) FROM object_record WHERE object_type_id = ? AND primary_key = 'a'",
                String.class,
                OBJECT_TYPE_ID
        );
        String mappingId = "86000000-0000-0000-0000-000000000010";
        String versionId = "86000000-0000-0000-0000-000000000011";
        String runId = "86000000-0000-0000-0000-000000000012";
        jdbcTemplate.update("""
                INSERT INTO object_property_contribution (
                    id, project_id, object_record_id, mapping_id, property_code, value_json,
                    source_version, source_run_id, source_priority, conflict_policy, winner
                ) VALUES (RANDOM_UUID(), ?, ?, ?, 'name', ? FORMAT JSON, ?, ?, 20, 'PRIORITY', true)
                """, PROJECT_ID, objectId, mappingId, "\"Alpha\"", versionId, runId);
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/lineage",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "YQ"
                        )
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].propertyCode").value("name"))
                .andExpect(jsonPath("$.data[0].value").value("Alpha"))
                .andExpect(jsonPath("$.data[0].mappingId").value(mappingId))
                .andExpect(jsonPath("$.data[0].sourcePriority").value(20))
                .andExpect(jsonPath("$.data[0].winner").value(true));
    }

    @Test
    void capsPageSizeAndRejectsInvalidPage() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .param("size", "999")
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(200));
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .param("page", "-1")
                        .cookie(token))
                .andExpect(status().isBadRequest());
    }

    @Test
    void enforcesObjectExploreAndProjectIsolation() throws Exception {
        var viewer = TestAuth.session(mockMvc, "analyst", "viewer123");
        var admin = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                OTHER_PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .cookie(viewer))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects",
                                OTHER_PROJECT_ID,
                                OBJECT_TYPE_ID
                        )
                        .cookie(admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsStableErrorsForMissingAndInvalidObjectKeys() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "bm90LWZvdW5k"
                        )
                        .cookie(token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_RECORD_NOT_FOUND"));
        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "invalid*key"
                        )
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_KEY_INVALID"));
    }

    @Test
    void listsOneHopLinksWithDirectionValidationAndSourceExistence() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "YQ"
                        )
                        .param("direction", "BOTH")
                        .param("size", "999")
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.size").value(200));

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "YQ"
                        )
                        .param("direction", "SIDEWAYS")
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_LINK_DIRECTION_INVALID"));

        mockMvc.perform(get(
                                "/api/v1/projects/{projectId}/object-types/{objectTypeId}/objects/{objectKey}/links",
                                PROJECT_ID,
                                OBJECT_TYPE_ID,
                                "bWlzc2luZw"
                        )
                        .cookie(token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_RECORD_NOT_FOUND"));
    }

    @Test
    void searchesSavesStaticSetAndTraversesWithRuntimeBoundaries() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");
        String query = """
                {
                  "objectTypeId":"%s",
                  "text":"Alpha",
                  "where":{"kind":"PREDICATE","operator":"GTE","property":"rank","value":1},
                  "sort":[{"field":"primaryKey","direction":"ASC"}],
                  "page":0,
                  "size":50
                }
                """.formatted(OBJECT_TYPE_ID);

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/search", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json").content(query).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].primaryKey").value("a"));

        String createBody = """
                {
                  "name":"Alpha snapshot",
                  "mode":"STATIC",
                  "visibility":"PRIVATE",
                  "query":%s
                }
                """.formatted(query);
        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/object-sets", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json").content(createBody).cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("STATIC"))
                .andExpect(jsonPath("$.data.memberCount").value(1))
                .andReturn().getResponse().getContentAsString();
        String setId = JsonPath.read(created, "$.data.id");

        jdbcTemplate.update("UPDATE object_record SET deleted_at = now() WHERE object_type_id = ? AND primary_key = 'a'", OBJECT_TYPE_ID);
        mockMvc.perform(post("/api/v1/projects/{projectId}/object-sets/{id}/resolve", PROJECT_ID, setId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(post("/api/v1/projects/{projectId}/object-query/traverse", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"objectTypeId":"%s","objectKey":"Yg","direction":"BOTH", "linkTypeIds":[],"maxDepth":2,"maxNodes":100}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes.length()").value(1))
                .andExpect(jsonPath("$.data.reachedDepth").value(0))
                .andExpect(jsonPath("$.data.truncated").value(false));
    }

    private void insertObject(String primaryKey, String properties, long version) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, ?, RANDOM_UUID())
                """,
                PROJECT_ID,
                OBJECT_TYPE_ID,
                ONTOLOGY_VERSION_ID,
                primaryKey,
                properties,
                properties,
                "f".repeat(64),
                version
        );
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM object_set WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_search_outbox WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_link WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_property_contribution WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_source_state WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
    }
}
