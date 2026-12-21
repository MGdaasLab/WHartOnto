package com.mgdaas.whartonto;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.ChangePasswordRequest;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.service.AuthService;
import com.mgdaas.whartonto.identity.service.SystemEntitlementResolver;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServicePasswordTests {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID IDENTITY_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Mock
    private UserAccountMapper userAccountMapper;
    @Mock
    private ProjectAuthorizationService projectAuthorizationService;
    @Mock
    private AuditEventService auditEventService;
    @Mock
    private AuthIdentityMapper identityMapper;
    @Mock
    private SystemEntitlementResolver entitlementResolver;
    @Mock
    private AuthSessionService sessionService;

    private PasswordEncoder passwordEncoder;
    private AuthService service;

    @BeforeEach
    void setUp() {
        passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        service = new AuthService(
                userAccountMapper,
                projectAuthorizationService,
                auditEventService,
                identityMapper,
                entitlementResolver,
                passwordEncoder,
                sessionService);
        CurrentUserContext.set(new CurrentUser(USER_ID, "admin", "Admin", "admin@example.test", 3));
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void changesLocalPasswordAndRevokesAllCurrentSessions() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(passwordEncoder.encode("admin"), "ARGON2ID", false)));
        when(identityMapper.updateCredential(eq(IDENTITY_ID), org.mockito.ArgumentMatchers.anyString(),
                eq("ARGON2ID"), eq(false))).thenReturn(1);
        when(identityMapper.incrementSecurityVersion(USER_ID)).thenReturn(1);
        when(userAccountMapper.incrementLegacyTokenVersion(USER_ID)).thenReturn(1);

        service.changePassword(new ChangePasswordRequest("admin", "new-admin-secret"));

        verify(identityMapper).updateCredential(
                eq(IDENTITY_ID),
                argThat(hash -> hash.startsWith("$argon2id$")
                        && passwordEncoder.matches("new-admin-secret", hash)),
                eq("ARGON2ID"),
                eq(false));
        verify(identityMapper).incrementSecurityVersion(USER_ID);
        verify(userAccountMapper).incrementLegacyTokenVersion(USER_ID);
        verify(sessionService).revokeUserSessions(USER_ID, "PASSWORD_CHANGED");
        verify(userAccountMapper, never()).updatePasswordAndTokenVersion(
                eq(USER_ID), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void acceptsCurrentNoopCredentialDuringPasswordChange() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity("{noop}admin", "NOOP_LEGACY", false)));
        when(identityMapper.updateCredential(eq(IDENTITY_ID), org.mockito.ArgumentMatchers.anyString(),
                eq("ARGON2ID"), eq(false))).thenReturn(1);
        when(identityMapper.incrementSecurityVersion(USER_ID)).thenReturn(1);
        when(userAccountMapper.incrementLegacyTokenVersion(USER_ID)).thenReturn(1);

        service.changePassword(new ChangePasswordRequest("admin", "new-admin-secret"));

        verify(sessionService).revokeUserSessions(USER_ID, "PASSWORD_CHANGED");
    }

    @Test
    void rejectsIncorrectCurrentPasswordWithoutMutatingCredentialsOrSessions() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(passwordEncoder.encode("admin"), "ARGON2ID", false)));

        assertThatThrownBy(() -> service.changePassword(
                new ChangePasswordRequest("wrong", "new-admin-secret")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo("AUTH_CURRENT_PASSWORD_INVALID"));

        verify(identityMapper, never()).updateCredential(
                eq(IDENTITY_ID), org.mockito.ArgumentMatchers.anyString(), eq("ARGON2ID"), eq(false));
        verify(identityMapper, never()).incrementSecurityVersion(USER_ID);
        verify(userAccountMapper, never()).incrementLegacyTokenVersion(USER_ID);
        verify(sessionService, never()).revokeUserSessions(USER_ID, "PASSWORD_CHANGED");
    }

    @Test
    void incorrectCurrentPasswordIsRejectedBeforeForceChangeStateIsConsulted() {
        // force_change 用户旧密码错误时：返回 invalid，而不是 reset required
        //（改密接口先校验旧密码，避免凭据错误者借此确认账号处于重置状态）。
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(passwordEncoder.encode("admin"), "ARGON2ID", true)));

        assertThatThrownBy(() -> service.changePassword(
                new ChangePasswordRequest("wrong", "new-admin-secret")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo("AUTH_CURRENT_PASSWORD_INVALID"));

        verify(identityMapper, never()).updateCredential(
                eq(IDENTITY_ID), org.mockito.ArgumentMatchers.anyString(), eq("ARGON2ID"), eq(false));
        verify(sessionService, never()).revokeUserSessions(USER_ID, "PASSWORD_CHANGED");
    }

    @Test
    void resetRequiredCredentialRejectsAnyCurrentPassword() {
        // 空/缺失哈希无法验证旧密码，一律返回 invalid（不再返回 reset required，
        // 该状态只能由管理员重置接口解除）。
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(null, "RESET_REQUIRED", true)));

        assertThatThrownBy(() -> service.changePassword(
                new ChangePasswordRequest("admin", "new-admin-secret")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo("AUTH_CURRENT_PASSWORD_INVALID"));
    }

    private static LocalIdentityView identity(String hash, String algorithm, boolean forceChange) {
        return new LocalIdentityView(
                USER_ID, IDENTITY_ID, "admin", hash, algorithm, forceChange,
                "SYSTEM_ADMIN", 3);
    }
}
