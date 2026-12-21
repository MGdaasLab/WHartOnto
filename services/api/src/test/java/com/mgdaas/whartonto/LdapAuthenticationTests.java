package com.mgdaas.whartonto;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.LoginRequest;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.auth.AuthenticationStrategyRegistry;
import com.mgdaas.whartonto.identity.auth.LocalAuthenticationStrategy;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.ldap.LdapAuthenticator;
import com.mgdaas.whartonto.identity.ldap.LdapBindAuthenticationSupport;
import com.mgdaas.whartonto.identity.ldap.LdapDirectoryUser;
import com.mgdaas.whartonto.identity.ldap.LdapProvisioningSupport;
import com.mgdaas.whartonto.identity.model.SystemRole;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * WHONTO-104: LDAP directory password verification as a backend of the LOCAL
 * strategy. Local credentials still win; directory users bind via LDAP and are
 * provisioned just-in-time when enabled.
 */
@ExtendWith(MockitoExtension.class)
class LdapAuthenticationTests {
    private static final String LOGIN_NAME = "directoryUser";
    private static final String DIRECTORY_PASSWORD = "directory-password";

    @Mock
    private com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper identityMapper;
    @Mock
    private com.mgdaas.whartonto.identity.mapper.UserAccountMapper userAccountMapper;
    @Mock
    private LdapAuthenticator ldapAuthenticator;
    @Mock
    private LdapProvisioningSupport provisioningSupport;

    private PasswordEncoder passwordEncoder;
    private AuthProperties properties;
    private LocalAuthenticationStrategy strategy;

    @BeforeEach
    void setUp() {
        passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        properties = new AuthProperties();
        properties.getLocal().setLdap(ldapEnabled());
        LocalAuthenticationStrategy configured = new LocalAuthenticationStrategy(
                identityMapper, userAccountMapper, passwordEncoder,
                new LdapBindAuthenticationSupport(ldapAuthenticator),
                provisioningSupport,
                properties);
        strategy = configured;
    }

    @Test
    void localCredentialsWinOverDirectoryWhenBothExist() {
        when(identityMapper.findActiveLocalIdentity(LOGIN_NAME))
                .thenReturn(Optional.of(LocalIdentityViews.of(
                        passwordEncoder.encode("local-secret"), "ARGON2ID", false)));
        when(userAccountMapper.findActiveById(LocalIdentityViews.USER_ID))
                .thenReturn(Optional.of(LocalIdentityViews.user(LOGIN_NAME)));

        AuthenticatedPrincipal principal = strategy.authenticate(new LoginRequest(LOGIN_NAME, "local-secret"));

        assertThat(principal.user().getUsername()).isEqualTo(LOGIN_NAME);
        verifyNoInteractions(ldapAuthenticator);
    }

    @Test
    void directoryUserBindsViaLdapAndIsProvisionedWhenEnabled() {
        when(identityMapper.findActiveLocalIdentity(LOGIN_NAME)).thenReturn(Optional.empty());
        LdapDirectoryUser directoryUser = new LdapDirectoryUser(
                LOGIN_NAME, "uid=directoryUser,ou=people,dc=example,dc=org",
                "Directory User", "directory.user@example.org");
        when(ldapAuthenticator.authenticate(LOGIN_NAME, DIRECTORY_PASSWORD))
                .thenReturn(Optional.of(directoryUser));
        when(provisioningSupport.provision(directoryUser))
                .thenReturn(AuthenticatedPrincipals.ofRole(SystemRole.USER));

        AuthenticatedPrincipal principal = strategy.authenticate(new LoginRequest(LOGIN_NAME, DIRECTORY_PASSWORD));

        assertThat(principal.systemRole()).isEqualTo(SystemRole.USER);
        assertThat(principal.credentialSource())
                .isEqualTo(com.mgdaas.whartonto.identity.auth.CredentialSource.LDAP);
        verify(ldapAuthenticator).authenticate(LOGIN_NAME, DIRECTORY_PASSWORD);
    }

    @Test
    void ldapUnavailableReportsExplicitErrorAndKeepsLocalLoginWorking() {
        when(identityMapper.findActiveLocalIdentity(LOGIN_NAME)).thenReturn(Optional.empty());
        when(ldapAuthenticator.authenticate(LOGIN_NAME, DIRECTORY_PASSWORD))
                .thenThrow(new AppException("AUTH_LDAP_UNAVAILABLE", "LDAP directory is unavailable"));

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest(LOGIN_NAME, DIRECTORY_PASSWORD)))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_LDAP_UNAVAILABLE"));

        // local admin path stays intact
        when(identityMapper.findActiveLocalIdentity("admin"))
                .thenReturn(Optional.of(LocalIdentityViews.of(
                        passwordEncoder.encode("admin"), "ARGON2ID", false)));
        when(userAccountMapper.findActiveById(LocalIdentityViews.USER_ID))
                .thenReturn(Optional.of(LocalIdentityViews.user("admin")));
        AuthenticatedPrincipal admin = strategy.authenticate(new LoginRequest("admin", "admin"));
        assertThat(admin.user().getUsername()).isEqualTo("admin");
    }

    @Test
    void directoryBindRejectedFailsLoginWithoutProvisioning() {
        when(identityMapper.findActiveLocalIdentity(LOGIN_NAME)).thenReturn(Optional.empty());
        when(ldapAuthenticator.authenticate(LOGIN_NAME, "wrong")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest(LOGIN_NAME, "wrong")))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_INVALID_CREDENTIALS"));

        verifyNoInteractions(provisioningSupport);
    }

    @Test
    void ldapDisabledKeepsExistingBehaviorEntirely() {
        properties.getLocal().setLdap(new AuthProperties.Local.Ldap()); // disabled by default
        when(identityMapper.findActiveLocalIdentity(LOGIN_NAME)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> strategy.authenticate(new LoginRequest(LOGIN_NAME, DIRECTORY_PASSWORD)))
                .isInstanceOfSatisfying(AppException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo("AUTH_INVALID_CREDENTIALS"));

        verifyNoInteractions(ldapAuthenticator, provisioningSupport);
    }

    @Test
    void registryStillResolvesLocalStrategyOnly() {
        AuthenticationStrategyRegistry registry =
                new AuthenticationStrategyRegistry(properties, List.of(strategy));
        registry.afterPropertiesSet();
        assertThat(registry.active().type()).isEqualTo(AuthStrategyType.LOCAL);
    }

    private static AuthProperties.Local.Ldap ldapEnabled() {
        AuthProperties.Local.Ldap ldap = new AuthProperties.Local.Ldap();
        ldap.setEnabled(true);
        ldap.setUrl("ldap://localhost:389");
        ldap.setBaseDn("ou=people,dc=example,dc=org");
        ldap.setSearchFilter("(&(objectClass=person)(uid={0}))");
        return ldap;
    }
}
