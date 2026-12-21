package com.mgdaas.whartonto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import jakarta.servlet.http.Cookie;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WHONTO-REST-PAT:/api/v1/** 的 PAT Bearer 认证契约。
 *
 * CLI/脚本 Agent(无 MCP 客户端、无浏览器会话)凭 PAT 直连 REST API:
 * - 有效 PAT -> 认证通过,双上下文(CurrentUserContext + SecurityContext)建立;
 * - 无/无效 PAT 且无会话 -> 401;
 * - 吊销的 PAT -> 401;
 * - PAT 与会话 cookie 并存时 PAT 优先(显式凭据胜过隐式会话);
 * - scope 门禁:受限 scope 的 PAT 访问对应域被拒(scope 语义与 MCP 通道一致)。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiV1PatAuthenticationTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void resetTokens() {
        jdbcTemplate.update("DELETE FROM api_token");
    }

    /** 用会话登录创建一枚 PAT,返回明文令牌。 */
    private String createPat(String... scopes) throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/session")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie session = login.getResponse().getCookie("WHARTONTO_SESSION");
        StringBuilder scopesJson = new StringBuilder("[");
        for (int i = 0; i < scopes.length; i++) {
            if (i > 0) {
                scopesJson.append(',');
            }
            scopesJson.append('"').append(scopes[i]).append('"');
        }
        scopesJson.append(']');
        String body = mockMvc.perform(post("/api/v1/me/tokens")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .cookie(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"rest-pat-test\",\"scopes\":" + scopesJson + "}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(body, "$.data.token");
    }

    @Test
    void patBearerAuthenticatesRestProjectList() throws Exception {
        String pat = createPat("mcp", "profile", "project:read", "ontology:read", "ontology:write");
        mockMvc.perform(get("/api/v1/projects")
                        .header("Authorization", "Bearer " + pat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").isNotEmpty());
    }

    @Test
    void missingOrInvalidBearerYields401() throws Exception {
        mockMvc.perform(get("/api/v1/projects"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/projects")
                        .header("Authorization", "Bearer whonto_invalidtoken0000000000000000000"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokedPatIsRejected() throws Exception {
        String pat = createPat("mcp", "project:read");
        jdbcTemplate.update("UPDATE api_token SET revoked_at = now()");
        mockMvc.perform(get("/api/v1/projects")
                        .header("Authorization", "Bearer " + pat))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void patWithoutProjectReadScopeIsRejectedForProjectEndpoints() throws Exception {
        // scope 受限:无 project:read -> /api/v1/projects 拒绝(与 MCP 工具同语义)
        String pat = createPat("mcp", "profile");
        mockMvc.perform(get("/api/v1/projects")
                        .header("Authorization", "Bearer " + pat))
                .andExpect(status().isForbidden());
    }

    @Test
    void sessionCookieStillWorksAlongsidePat() throws Exception {
        // 会话链不受影响:无 Authorization 头时走 Cookie 认证
        MvcResult login = mockMvc.perform(post("/api/v1/auth/session")
                        .with(SecurityMockMvcRequestPostProcessors.csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie session = login.getResponse().getCookie("WHARTONTO_SESSION");
        mockMvc.perform(get("/api/v1/projects").cookie(session))
                .andExpect(status().isOk());
    }

    @Test
    void patWorksForOntologyBranchEndpoints() throws Exception {
        // 分支工作流端点(REST-API.md 技能通道的核心)用 PAT 打通
        String pat = createPat("mcp", "profile", "project:read", "ontology:read", "ontology:write");
        mockMvc.perform(get("/api/v1/projects/" + PROJECT_ID + "/ontology/branches")
                        .header("Authorization", "Bearer " + pat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void validPatWriteIsCsrfExempt() throws Exception {
        // 修复契约(WHONTO CSRF 缺陷):携带有效 PAT 的 REST 写操作豁免双提交校验,
        // 无 XSRF-TOKEN cookie/头也应成功,而非裸 403;分支名加时间戳避免重复冲突。
        // scope 说明:RestScopeGate 按路径首段判域,projects/{id}/ontology/** 写操作
        // 要求 project:write(与 REST-API.md 的域描述并存),故令牌同时带两域写权限
        String pat = createPat("mcp", "profile", "project:read", "project:write",
                "ontology:read", "ontology:write");
        String branchName = "csrf-exempt-probe-" + System.currentTimeMillis();
        mockMvc.perform(post("/api/v1/projects/" + PROJECT_ID + "/ontology/branches")
                        .header("Authorization", "Bearer " + pat)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + branchName + "\",\"description\":\"PAT CSRF 豁免探针\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void invalidPatBearerWriteYields401NotBareCsrf403() throws Exception {
        // 无效 PAT:认证过滤器 401 在前(带封套),不会被 CSRF 层先拦成裸 403
        mockMvc.perform(post("/api/v1/me/tokens")
                        .header("Authorization", "Bearer whonto_invalidtoken0000000000000000000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"probe\",\"scopes\":[\"mcp\"]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_INVALID_TOKEN"));
    }
}
