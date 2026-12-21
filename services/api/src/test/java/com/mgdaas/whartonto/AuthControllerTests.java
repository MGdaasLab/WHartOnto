package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import jakarta.servlet.http.Cookie;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void resetAuthTestUsers() {
        jdbcTemplate.update("""
                UPDATE user_account
                SET display_name = '平台管理员',
                    email = 'admin@whartonto.local',
                    avatar_url = NULL,
                    password_hash = NULL,
                    token_version = 0,
                    security_version = 0
                WHERE username = 'admin'
                """);
        jdbcTemplate.update("""
                UPDATE user_account
                SET display_name = '业务分析师',
                    email = 'analyst@whartonto.local',
                    avatar_url = NULL,
                    password_hash = NULL,
                    token_version = 0,
                    security_version = 0
                WHERE username = 'analyst'
                """);
        jdbcTemplate.update("""
                UPDATE local_credential
                SET password_hash = '{noop}admin',
                    password_algorithm = 'NOOP_LEGACY',
                    credential_version = 0,
                    force_change = false
                WHERE user_identity_id = '20000000-0000-0000-0000-000000000001'
                """);
        jdbcTemplate.update("""
                UPDATE local_credential
                SET password_hash = '{noop}analyst',
                    password_algorithm = 'NOOP_LEGACY',
                    credential_version = 0,
                    force_change = false
                WHERE user_identity_id = '20000000-0000-0000-0000-000000000002'
                """);
    }

    @Test
    void sessionLoginReturnsCookieAndMeReturnsCurrentUserProjects() throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("WHARTONTO_SESSION"))
                .andExpect(cookie().httpOnly("WHARTONTO_SESSION", true))
                .andExpect(jsonPath("$.data.user.username").value("admin"))
                .andExpect(jsonPath("$.data.systemRole").value("SYSTEM_ADMIN"))
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(jsonPath("$.data.tokenType").doesNotExist())
                .andExpect(jsonPath("$.data.systemPermissions.length()").value(9))
                .andExpect(jsonPath("$.data.systemPermissions", hasItems(
                        "SYSTEM_USER_READ",
                        "SYSTEM_USER_MANAGE",
                        "SYSTEM_AUDIT_READ",
                        "SYSTEM_AI_CONFIG_READ",
                        "SYSTEM_AI_CONFIG_MANAGE",
                        "SYSTEM_MENU_READ",
                        "SYSTEM_MENU_MANAGE",
                        "SYSTEM_OAUTH_CLIENT_READ",
                        "SYSTEM_OAUTH_CLIENT_MANAGE"
                )))
                .andReturn();

        Cookie session = login.getResponse().getCookie("WHARTONTO_SESSION");
        mockMvc.perform(get("/api/v1/auth/me")
                .with(csrf())
                .cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("admin"))
                .andExpect(jsonPath("$.data.systemRole").value("SYSTEM_ADMIN"))
                .andExpect(jsonPath("$.data.systemPermissions.length()").value(9))
                .andExpect(jsonPath("$.data.systemPermissions", hasItems(
                        "SYSTEM_USER_READ",
                        "SYSTEM_USER_MANAGE",
                        "SYSTEM_AUDIT_READ",
                        "SYSTEM_AI_CONFIG_READ",
                        "SYSTEM_AI_CONFIG_MANAGE",
                        "SYSTEM_MENU_READ",
                        "SYSTEM_MENU_MANAGE",
                        "SYSTEM_OAUTH_CLIENT_READ",
                        "SYSTEM_OAUTH_CLIENT_MANAGE"
                )))
                .andExpect(jsonPath("$.data.projects.length()", greaterThanOrEqualTo(2)));
    }

    @Test
    void logoutRevokesTheServerSessionAndExpiresTheCookie() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);

        mockMvc.perform(delete("/api/v1/auth/session")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("WHARTONTO_SESSION", 0))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));

        mockMvc.perform(get("/api/v1/auth/me").cookie(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void regularUserDoesNotReceiveSystemAdministrationPermissions() throws Exception {
        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"analyst\",\"password\":\"analyst\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.systemRole").value("USER"))
                .andExpect(jsonPath("$.data.systemPermissions").isEmpty());
    }

    @Test
    void apiRequiresSessionCookie() throws Exception {
        mockMvc.perform(get("/api/v1/projects"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sessionIssuedBeforeSecurityVersionIncrementIsRejected() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);

        jdbcTemplate.update("UPDATE user_account SET security_version = security_version + 1 WHERE username = ?", "admin");

        mockMvc.perform(get("/api/v1/auth/me")
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"));
    }

    @Test
    void profileCanBeReadAndUpdatedForCurrentUser() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);
        String avatarUrl = "data:image/png;base64,iVBORw0KGgo=";

        mockMvc.perform(get("/api/v1/auth/profile")
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.displayName").value("平台管理员"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/auth/profile")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "displayName": "平台管理员新名",
                                  "email": "admin.new@local",
                                  "avatarUrl": "%s"
                                }
                                """.formatted(avatarUrl)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("平台管理员新名"))
                .andExpect(jsonPath("$.data.email").value("admin.new@local"))
                .andExpect(jsonPath("$.data.avatarUrl").value(avatarUrl));

        mockMvc.perform(get("/api/v1/auth/me")
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.displayName").value("平台管理员新名"))
                .andExpect(jsonPath("$.data.user.email").value("admin.new@local"))
                .andExpect(jsonPath("$.data.user.avatarUrl").value(avatarUrl));
    }

    @Test
    void profileRejectsUnsupportedAvatarUrl() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/v1/auth/profile")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "displayName": "平台管理员",
                                  "email": "admin@whartonto.local",
                                  "avatarUrl": "data:text/plain;base64,SGVsbG8="
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AUTH_AVATAR_INVALID"));
    }

    @Test
    void passwordChangeRejectsIncorrectCurrentPassword() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);

        mockMvc.perform(post("/api/v1/auth/profile/password")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong\",\"newPassword\":\"new-secret\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AUTH_CURRENT_PASSWORD_INVALID"));
    }

    @Test
    void passwordChangeRevokesOldSessionAndAllowsNewPasswordLogin() throws Exception {
        Cookie session = TestAuth.adminSession(mockMvc);

        mockMvc.perform(post("/api/v1/auth/profile/password")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"admin\",\"newPassword\":\"new-admin-secret\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/me")
                        .with(csrf())
                        .cookie(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"));

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"new-admin-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("admin"));
    }

    @Test
    void forcedResetUserWithWrongPasswordGetsInvalidCredentialsNotResetHint() throws Exception {
        // 模拟 V28 迁移产生的 force_change 账号
        jdbcTemplate.update("""
                UPDATE local_credential
                SET force_change = true
                WHERE user_identity_id = '20000000-0000-0000-0000-000000000001'
                """);

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_INVALID_CREDENTIALS"));
    }

    @Test
    void forcedResetUserWithCorrectPasswordGetsResetRequiredHint() throws Exception {
        jdbcTemplate.update("""
                UPDATE local_credential
                SET force_change = true
                WHERE user_identity_id = '20000000-0000-0000-0000-000000000001'
                """);

        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_PASSWORD_RESET_REQUIRED"))
                // 不应发放会话
                .andExpect(cookie().doesNotExist("WHARTONTO_SESSION"));
    }

    @Test
    void adminPasswordResetClearsForceChangeAndAllowsLoginWithNewPassword() throws Exception {
        Cookie adminSession = TestAuth.adminSession(mockMvc);

        jdbcTemplate.update("""
                UPDATE local_credential
                SET force_change = true
                WHERE user_identity_id = '20000000-0000-0000-0000-000000000001'
                """);

        mockMvc.perform(post("/api/v1/system/users/00000000-0000-0000-0000-000000000001/password-reset")
                        .with(csrf())
                        .cookie(adminSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"fresh-admin-secret\"}"))
                .andExpect(status().isOk());

        // 管理员自身会话被撤销（安全变更）
        mockMvc.perform(get("/api/v1/auth/me")
                        .with(csrf())
                        .cookie(adminSession))
                .andExpect(status().isUnauthorized());

        // 新密码可登录，且不再提示 reset required
        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"fresh-admin-secret\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.username").value("admin"));
    }

    @Test
    void viewerCannotCreateOntologyObjectType() throws Exception {
        Cookie session = TestAuth.session(mockMvc, "analyst", "analyst");
        String body = "{\"code\":\"viewer_forbidden\",\"name\":\"Viewer 禁写\",\"description\":\"\",\"primaryKeyProperty\":\"id\"}";

        mockMvc.perform(post("/api/v1/projects/10000000-0000-0000-0000-000000000002/ontology/object-types")
                        .with(csrf())
                        .cookie(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }
}
