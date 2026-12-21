package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SystemUserControllerTests {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void listUsersMarksLocalVersusDirectoryCredentials() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);

        // 造一个只有 LDAP 目录身份的账号：无本地凭据，重置密码不适用
        jdbcTemplate.update("""
                INSERT INTO user_account (id, username, display_name, email, status, system_role)
                VALUES ('30000000-0000-0000-0000-000000000001', 'ldap:alice', '目录用户', null, 'ACTIVE', 'USER')
                """);
        jdbcTemplate.update("""
                INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status, distinguished_name)
                VALUES ('31000000-0000-0000-0000-000000000001', '30000000-0000-0000-0000-000000000001',
                        'LDAP', 'alice', 'ACTIVE', 'cn=alice,ou=people,dc=corp,dc=local')
                """);
        jdbcTemplate.update("""
                INSERT INTO system_role_assignment (user_id, role_source, system_role)
                VALUES ('30000000-0000-0000-0000-000000000001', 'LDAP', 'USER')
                """);

        mockMvc.perform(get("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                // 本地账号（admin）有本地凭据
                .andExpect(jsonPath("$.data[?(@.username == 'admin')].hasLocalCredential", hasItem(true)))
                // LDAP 目录账号没有本地凭据，前端据此禁用「重置密码」
                .andExpect(jsonPath("$.data[?(@.username == 'ldap:alice')].hasLocalCredential", hasItem(false)));
    }

    @Test
    void systemAdminCanListCreateAndUpdateUsers() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);

        mockMvc.perform(get("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].username", hasItem("admin")))
                .andExpect(jsonPath("$.data[*].systemRole", hasItem("SYSTEM_ADMIN")));

        String response = mockMvc.perform(post("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "operator",
                                  "displayName": "运营人员",
                                  "email": "operator@whartonto.local",
                                  "password": "operator123",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("operator"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.systemRole").value("USER"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String userId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(patch("/api/v1/system/users/{userId}", userId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "displayName": "系统审计员",
                                  "email": "auditor@whartonto.local",
                                  "status": "DISABLED",
                                  "systemRole": "SYSTEM_AUDITOR"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("系统审计员"))
                .andExpect(jsonPath("$.data.email").value("auditor@whartonto.local"))
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.systemRole").value("SYSTEM_AUDITOR"));
    }

    @Test
    void regularUserCannotManageSystemUsers() throws Exception {
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");

        mockMvc.perform(get("/api/v1/system/users")
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SYSTEM_FORBIDDEN"));
    }

    @Test
    void createdUserCanLogInWithArgon2Credential() throws Exception {
        var adminSession = TestAuth.adminSession(mockMvc);

        mockMvc.perform(post("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "operator-login",
                                  "displayName": "运营登录员",
                                  "email": "operator.login@whartonto.local",
                                  "password": "operator-secret",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("operator-login"));

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"operator-login\",\"password\":\"operator-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("operator-login"));
    }

    @Test
    void disablingUserRevokesExistingSession() throws Exception {
        var adminSession = TestAuth.adminSession(mockMvc);

        String response = mockMvc.perform(post("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "operator-disable",
                                  "displayName": "待禁用用户",
                                  "email": "operator.disable@whartonto.local",
                                  "password": "operator-secret",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String userId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");

        var userSession = TestAuth.session(mockMvc, "operator-disable", "operator-secret");
        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("operator-disable"));

        mockMvc.perform(patch("/api/v1/system/users/{userId}", userId)
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "displayName": "待禁用用户",
                                  "email": "operator.disable@whartonto.local",
                                  "status": "DISABLED",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));

        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"));
    }

    @Test
    void changingSystemRoleRevokesExistingSession() throws Exception {
        var adminSession = TestAuth.adminSession(mockMvc);

        String response = mockMvc.perform(post("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "operator-role",
                                  "displayName": "待改角色用户",
                                  "email": "operator.role@whartonto.local",
                                  "password": "operator-secret",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String userId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");

        var userSession = TestAuth.session(mockMvc, "operator-role", "operator-secret");
        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/system/users/{userId}", userId)
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "displayName": "待改角色用户",
                                  "email": "operator.role@whartonto.local",
                                  "status": "ACTIVE",
                                  "systemRole": "SYSTEM_AUDITOR"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemRole").value("SYSTEM_AUDITOR"));

        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"));
    }

    @Test
    void regularUserCannotResetPasswords() throws Exception {
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");

        mockMvc.perform(post("/api/v1/system/users/00000000-0000-0000-0000-000000000001/password-reset")
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"whatever-secret\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("SYSTEM_FORBIDDEN"));
    }

    @Test
    void passwordResetOnUnknownUserReturns404() throws Exception {
        var adminSession = TestAuth.adminSession(mockMvc);

        mockMvc.perform(post("/api/v1/system/users/99999999-9999-9999-9999-999999999999/password-reset")
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"whatever-secret\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SYSTEM_USER_NOT_FOUND"));
    }

    @Test
    void passwordResetRevokesTargetUserSessionsAndUnlocksLogin() throws Exception {
        var adminSession = TestAuth.adminSession(mockMvc);

        String response = mockMvc.perform(post("/api/v1/system/users")
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "operator-reset",
                                  "displayName": "待重置用户",
                                  "email": "operator.reset@whartonto.local",
                                  "password": "operator-secret",
                                  "systemRole": "USER"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String userId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");

        var userSession = TestAuth.session(mockMvc, "operator-reset", "operator-secret");
        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isOk());

        // 管理员重置密码后：旧会话失效、旧密码作废、新密码可登录
        mockMvc.perform(post("/api/v1/system/users/{userId}/password-reset", userId)
                        .with(csrf())
                        .cookie(adminSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"operator-fresh-secret\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me").cookie(userSession))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"operator-reset\",\"password\":\"operator-secret\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"operator-reset\",\"password\":\"operator-fresh-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("operator-reset"));
    }
}
