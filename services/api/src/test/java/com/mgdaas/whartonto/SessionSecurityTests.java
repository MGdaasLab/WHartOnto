package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.security.SessionAuthenticationFilter;
import com.mgdaas.whartonto.identity.session.AuthRuntimeStateService;
import com.mgdaas.whartonto.identity.session.AuthSession;
import com.mgdaas.whartonto.identity.session.AuthSessionCookieService;
import com.mgdaas.whartonto.identity.session.AuthSessionRepository;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import jakarta.servlet.http.Cookie;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SessionSecurityTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private AuthSessionService sessionService;

    @Autowired
    private AuthSessionRepository sessionRepository;

    @Autowired
    private AuthRuntimeStateService runtimeStateService;

    @Autowired
    private UserAccountMapper userAccountMapper;

    @AfterEach
    void clearSessionsAndContexts() {
        sessionRepository.deleteAll();
        CurrentUserContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void protectedApiRejectsUnauthenticatedRequest() throws Exception {
        mockMvc.perform(get("/api/v1/projects"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validSessionCookieAuthenticatesRequestAndClearsContextsAfterward() throws Exception {
        mockMvc.perform(get("/api/v1/projects").cookie(validSessionCookie()))
                .andExpect(status().isOk());

        assertThat(CurrentUserContext.current()).isEmpty();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void invalidSessionCookieReturnsStableUnauthorizedResponse() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/projects")
                        .with(csrf())
                        .cookie(new Cookie(AuthSessionCookieService.COOKIE_NAME, "revoked-session")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"))
                .andReturn();

        Cookie cleared = result.getResponse().getCookie(AuthSessionCookieService.COOKIE_NAME);
        assertThat(cleared).isNotNull();
        assertThat(cleared.getValue()).isEmpty();
        assertThat(cleared.getMaxAge()).isZero();
        assertThat(cleared.isHttpOnly()).isTrue();
    }

    @Test
    void invalidSessionOnStateChangingRequestIsClearedBeforeCsrfRejection() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/projects/{projectId}/switch", PROJECT_ID)
                        .cookie(new Cookie(AuthSessionCookieService.COOKIE_NAME, "revoked-session")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_SESSION_INVALID"))
                .andReturn();

        Cookie cleared = result.getResponse().getCookie(AuthSessionCookieService.COOKIE_NAME);
        assertThat(cleared).isNotNull();
        assertThat(cleared.getValue()).isEmpty();
        assertThat(cleared.getMaxAge()).isZero();
    }

    @Test
    void sessionAuthenticationFilterIsOnlyRegisteredInSecurityChain() {
        FilterRegistrationBean<?> registration = applicationContext
                .getBeansOfType(FilterRegistrationBean.class)
                .values()
                .stream()
                .filter(candidate -> candidate.getFilter() instanceof SessionAuthenticationFilter)
                .findFirst()
                .orElse(null);

        assertThat(registration).isNotNull();
        assertThat(registration.isEnabled()).isFalse();
    }

    @Test
    void stateChangingRequestRequiresMatchingCsrfCookieAndHeader() throws Exception {
        Cookie session = validSessionCookie();

        mockMvc.perform(post("/api/v1/projects/{projectId}/switch", PROJECT_ID)
                        .cookie(session))
                .andExpect(status().isForbidden());

        MvcResult csrfBootstrap = mockMvc.perform(get("/api/v1/projects").cookie(session))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();
        Cookie csrf = csrfBootstrap.getResponse().getCookie("XSRF-TOKEN");

        mockMvc.perform(post("/api/v1/projects/{projectId}/switch", PROJECT_ID)
                        .with(csrf())
                        .cookie(session, csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk())
                .andExpect(cookie().doesNotExist("XSRF-TOKEN"));

        mockMvc.perform(delete("/api/v1/auth/session")
                        .with(csrf())
                        .cookie(session, csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge(AuthSessionCookieService.COOKIE_NAME, 0));
    }

    @Test
    void csrfDeniedSessionWriteReturnsEnvelopeHint() throws Exception {
        // 修复契约(WHONTO CSRF 缺陷):会话写操作缺 CSRF 头时返回业务封套
        // errorCode=CSRF_TOKEN_REQUIRED 与处置指引,而非 Spring 默认裸 403 body
        Cookie session = validSessionCookie();
        mockMvc.perform(post("/api/v1/projects/{projectId}/switch", PROJECT_ID)
                        .cookie(session))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("CSRF_TOKEN_REQUIRED"))
                .andExpect(jsonPath("$.message").value(Matchers.containsString("X-XSRF-TOKEN")));
    }

    @Test
    void invalidSessionCookieOnPublicAuthConfigClearsCookieAndReturnsConfig() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/auth/config")
                        .cookie(new Cookie(AuthSessionCookieService.COOKIE_NAME, "revoked-session")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        Cookie cleared = result.getResponse().getCookie(AuthSessionCookieService.COOKIE_NAME);
        assertThat(cleared).isNotNull();
        assertThat(cleared.getValue()).isEmpty();
        assertThat(cleared.getMaxAge()).isZero();
    }

    private Cookie validSessionCookie() {
        UserAccount admin = userAccountMapper.findActiveById(ADMIN_ID).orElseThrow();
        AuthSession session = sessionService.create(
                admin.getId(),
                AuthStrategyType.LOCAL,
                runtimeStateService.requireCurrent().authEpoch(),
                admin.getSecurityVersion());
        return new Cookie(AuthSessionCookieService.COOKIE_NAME, session.id());
    }
}
