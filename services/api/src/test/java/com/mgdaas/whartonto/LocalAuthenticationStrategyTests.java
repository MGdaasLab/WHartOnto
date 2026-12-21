package com.mgdaas.whartonto;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.LoginRequest;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.auth.AuthenticationStrategyRegistry;
import com.mgdaas.whartonto.identity.auth.LocalAuthenticationStrategy;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.ldap.LdapBindAuthenticationSupport;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocalAuthenticationStrategyTests {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID IDENTITY_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @Mock
    private AuthIdentityMapper identityMapper;
    @Mock
    private UserAccountMapper userAccountMapper;

    private PasswordEncoder passwordEncoder;
    private LocalAuthenticationStrategy strategy;
    private final com.mgdaas.whartonto.identity.ldap.LdapAuthenticator ldapAuthenticatorStub =
            (loginName, password) -> Optional.empty();
    private final com.mgdaas.whartonto.identity.ldap.LdapProvisioningSupport provisioningStub =
            directoryUser -> {
                throw new IllegalStateException("LDAP provisioning is not configured");
            };

    @BeforeEach
    void setUp() {
        passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        strategy = new LocalAuthenticationStrategy(
                identityMapper, userAccountMapper, passwordEncoder,
                new LdapBindAuthenticationSupport(ldapAuthenticatorStub),
                provisioningStub,
                new AuthProperties());
    }

    @Test
    void authenticatesNoopCredentialAndUpgradesItToArgon2id() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity("{noop}admin", "NOOP_LEGACY", false)));
        when(identityMapper.updateCredential(eq(IDENTITY_ID), anyString(), eq("ARGON2ID"), eq(false)))
                .thenReturn(1);
        when(userAccountMapper.findActiveById(USER_ID)).thenReturn(Optional.of(user("admin")));

        AuthenticatedPrincipal principal = strategy.authenticate(new LoginRequest("admin", "admin"));

        assertThat(principal.user().getUsername()).isEqualTo("admin");
        assertThat(principal.systemRole()).isEqualTo(SystemRole.SYSTEM_ADMIN);
        ArgumentCaptor<String> hashCaptor = ArgumentCaptor.forClass(String.class);
        verify(identityMapper).updateCredential(
                eq(IDENTITY_ID), hashCaptor.capture(), eq("ARGON2ID"), eq(false));
        assertThat(hashCaptor.getValue()).startsWith("$argon2id$");
        assertThat(passwordEncoder.matches("admin", hashCaptor.getValue())).isTrue();
    }

    @Test
    void authenticatesPlaintextLegacyCredentialAndUpgradesItToArgon2id() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity("admin", "PLAINTEXT_LEGACY", false)));
        when(identityMapper.updateCredential(eq(IDENTITY_ID), anyString(), eq("ARGON2ID"), eq(false)))
                .thenReturn(1);
        when(userAccountMapper.findActiveById(USER_ID)).thenReturn(Optional.of(user("admin")));

        strategy.authenticate(new LoginRequest("admin", "admin"));

        verify(identityMapper).updateCredential(
                eq(IDENTITY_ID), anyString(), eq("ARGON2ID"), eq(false));
    }

    @Test
    void rejectsInvalidCredentialsWithoutUpgradingCredential() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(passwordEncoder.encode("admin"), "ARGON2ID", false)));

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest("admin", "wrong")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_INVALID_CREDENTIALS"));

        verify(identityMapper, never()).updateCredential(eq(IDENTITY_ID), anyString(), anyString(), eq(false));
        verify(userAccountMapper, never()).findActiveById(USER_ID);
    }

    @Test
    void requiresPasswordResetOnlyWhenPasswordMatchesButForceChangeIsSet() {
        // 密码错误：即便账号被标记 force_change，也只返回 invalid credentials，
        // 不泄露「用户名存在且被要求重置密码」的信息。
        assertInvalidCredentials(identity(passwordEncoder.encode("admin"), "ARGON2ID", true), "wrong");
        assertInvalidCredentials(identity(null, "RESET_REQUIRED", true), "admin");
        assertInvalidCredentials(identity("   ", "RESET_REQUIRED", true), "admin");

        // 密码正确 + force_change：明确提示需要重置（合法用户得到指引）。
        assertPasswordResetRequired(identity(passwordEncoder.encode("admin"), "ARGON2ID", true), "admin");
    }

    @Test
    void neverUsesUsernameAsMissingPasswordFallback() {
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(identity(null, "RESET_REQUIRED", false)));

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest("admin", "admin")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_INVALID_CREDENTIALS"));
    }

    @Test
    void registryRejectsConfiguredStrategyThatIsNotInstalled() {
        AuthProperties properties = new AuthProperties();
        properties.setStrategy(AuthStrategyType.LOCAL);
        AuthenticationStrategyRegistry registry =
                new AuthenticationStrategyRegistry(properties, List.of());

        assertThatThrownBy(registry::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LOCAL strategy is not installed");
    }

    @Test
    void registryRejectsDuplicateImplementationsForConfiguredStrategy() {
        AuthProperties properties = new AuthProperties();
        properties.setStrategy(AuthStrategyType.LOCAL);
        AuthenticationStrategyRegistry registry =
                new AuthenticationStrategyRegistry(properties, List.of(strategy, strategy));

        assertThatThrownBy(registry::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Multiple authentication strategies are installed for LOCAL");
    }

    @Test
    void registryReturnsTheSingleConfiguredStrategy() {
        AuthProperties properties = new AuthProperties();
        AuthenticationStrategyRegistry registry =
                new AuthenticationStrategyRegistry(properties, List.of(strategy));

        registry.afterPropertiesSet();

        assertThat(registry.active()).isSameAs(strategy);
    }

    private void assertPasswordResetRequired(LocalIdentityView identity, String password) {
        when(identityMapper.findActiveLocalIdentity("admin")).thenReturn(Optional.of(identity));

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest("admin", password)))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_PASSWORD_RESET_REQUIRED"));
    }

    private void assertInvalidCredentials(LocalIdentityView identity, String password) {
        when(identityMapper.findActiveLocalIdentity("admin")).thenReturn(Optional.of(identity));

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest("admin", password)))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_INVALID_CREDENTIALS"));
    }

    private static LocalIdentityView identity(String hash, String algorithm, boolean forceChange) {
        return new LocalIdentityView(
                USER_ID, IDENTITY_ID, "admin", hash, algorithm, forceChange,
                "SYSTEM_ADMIN", 3);
    }

    private static UserAccount user(String username) {
        UserAccount user = new UserAccount();
        user.setId(USER_ID);
        user.setUsername(username);
        user.setStatus("ACTIVE");
        user.setSecurityVersion(3);
        return user;
    }
}
