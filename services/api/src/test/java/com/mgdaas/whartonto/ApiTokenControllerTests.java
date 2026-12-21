package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import jakarta.servlet.http.Cookie;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 个人访问令牌 REST 契约:创建(明文仅返回一次)、列表(不泄露哈希)、吊销。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiTokenControllerTests {

    private static final String ADMIN_USER_ID = "00000000-0000-0000-0000-000000000001";
    private static final String ANALYST_USER_ID = "00000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void resetTokens() {
        jdbcTemplate.update("DELETE FROM api_token");
    }

    private Cookie login(String username, String password) throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return login.getResponse().getCookie("WHARTONTO_SESSION");
    }

    @Test
    void listReturnsOwnTokensWithoutHash() throws Exception {
        Cookie session = login("admin", "admin");
        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"mcp-claude\",\"scopes\":[\"mcp\",\"profile\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.scopes", hasSize(2)));

        mockMvc.perform(get("/api/v1/me/tokens").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].name").value("mcp-claude"))
                .andExpect(jsonPath("$.data[0].id").isNotEmpty())
                .andExpect(jsonPath("$.data[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].scopes", hasSize(2)))
                .andExpect(jsonPath("$.data[0].lastUsedAt").doesNotExist())
                .andExpect(jsonPath("$.data[0].revokedAt").doesNotExist())
                .andExpect(jsonPath("$.data[0].token").doesNotExist())
                .andExpect(jsonPath("$.data[0].tokenHash").doesNotExist());
    }

    @Test
    void createRequiresNonEmptyScopes() throws Exception {
        Cookie session = login("admin", "admin");
        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"no-scopes\",\"scopes\":[]}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"no-scopes\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createRejectsMissingMcpMasterScope() throws Exception {
        Cookie session = login("admin", "admin");
        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"read-only\",\"scopes\":[\"profile\",\"ontology:read\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("API_TOKEN_SCOPE_INVALID"));
    }

    @Test
    void createRejectsUnknownScope() throws Exception {
        Cookie session = login("admin", "admin");
        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"bad\",\"scopes\":[\"mcp\",\"does:not:exist\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("API_TOKEN_SCOPE_INVALID"));
    }

    @Test
    void listOnlyReturnsTokensOfCurrentUser() throws Exception {
        Cookie admin = login("admin", "admin");
        mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"admin-token\",\"scopes\":[\"mcp\"]}"));

        Cookie analyst = login("analyst", "analyst");
        mockMvc.perform(get("/api/v1/me/tokens").cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void listOrdersByCreatedAtDescendingAndMarksRevoked() throws Exception {
        Cookie session = login("admin", "admin");
        String firstId = JsonPath.read(
                mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"first\",\"scopes\":[\"mcp\"]}"))
                        .andReturn().getResponse().getContentAsString(), "$.data.id");
        Thread.sleep(10);
        String secondId = JsonPath.read(
                mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"second\",\"scopes\":[\"mcp\"]}"))
                        .andReturn().getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(delete("/api/v1/me/tokens/" + firstId).with(csrf()).cookie(session))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/me/tokens").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].id").value(secondId))
                .andExpect(jsonPath("$.data[0].name").value("second"))
                .andExpect(jsonPath("$.data[0].revokedAt").doesNotExist())
                .andExpect(jsonPath("$.data[1].id").value(firstId))
                .andExpect(jsonPath("$.data[1].revokedAt").isNotEmpty());
    }

    @Test
    void revokedTokensStayVisibleUntilListedThenRemainRevoked() throws Exception {
        Cookie session = login("admin", "admin");
        String tokenId = JsonPath.read(
                mockMvc.perform(post("/api/v1/me/tokens").with(csrf()).cookie(session)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"doomed\",\"scopes\":[\"mcp\"]}"))
                        .andReturn().getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(delete("/api/v1/me/tokens/" + tokenId).with(csrf()).cookie(session))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/me/tokens/" + tokenId).with(csrf()).cookie(session))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/me/tokens").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].revokedAt").isNotEmpty());
    }

    @Test
    void listRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/me/tokens"))
                .andExpect(status().isUnauthorized());
    }
}
