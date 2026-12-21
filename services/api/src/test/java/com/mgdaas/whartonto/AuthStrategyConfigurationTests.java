package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.model.SystemRole;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class AuthStrategyConfigurationTests {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void bindsLocalStrategyAndSessionProperties() {
        contextRunner
                .withPropertyValues(
                        "whartonto.auth.strategy=LOCAL",
                        "whartonto.auth.session.store=memory",
                        "whartonto.auth.session.idle-timeout=15m",
                        "whartonto.auth.session.absolute-timeout=6h",
                        "whartonto.auth.session.cookie-secure=false",
                        "whartonto.auth.local.password-algorithm=ARGON2ID")
                .run(context -> {
                    AuthProperties properties = context.getBean(AuthProperties.class);

                    assertThat(properties.getStrategy()).isEqualTo(AuthStrategyType.LOCAL);
                    assertThat(properties.getSession().getStore()).isEqualTo("memory");
                    assertThat(properties.getSession().getIdleTimeout()).isEqualTo(Duration.ofMinutes(15));
                    assertThat(properties.getSession().getAbsoluteTimeout()).isEqualTo(Duration.ofHours(6));
                    assertThat(properties.getSession().isCookieSecure()).isFalse();
                    assertThat(properties.getLocal().getPasswordAlgorithm()).isEqualTo("ARGON2ID");
                });
    }

    @Test
    void rejectsUnknownAuthenticationStrategy() {
        contextRunner
                .withPropertyValues("whartonto.auth.strategy=SAML")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasMessageContaining("Could not bind properties to 'AuthProperties'");
                });
    }

    @Test
    void rejectsRetiredOidcAuthenticationStrategy() {
        contextRunner
                .withPropertyValues("whartonto.auth.strategy=OIDC")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasMessageContaining("Could not bind properties to 'AuthProperties'");
                });
    }

    @Test
    void bindsLdapBackendPropertiesUnderLocalStrategy() {
        contextRunner
                .withPropertyValues(
                        "whartonto.auth.strategy=LOCAL",
                        "whartonto.auth.local.ldap.enabled=true",
                        "whartonto.auth.local.ldap.url=ldaps://directory.example.org:636",
                        "whartonto.auth.local.ldap.base-dn=ou=people,dc=example,dc=org",
                        "whartonto.auth.local.ldap.bind-dn=cn=whartonto,ou=services,dc=example,dc=org",
                        "whartonto.auth.local.ldap.bind-password=secret",
                        "whartonto.auth.local.ldap.search-filter=(&(objectClass=person)(sAMAccountName={0}))",
                        "whartonto.auth.local.ldap.jit-provisioning-enabled=false",
                        "whartonto.auth.local.ldap.jit-default-role=USER",
                        "whartonto.auth.local.ldap.connect-timeout=3s",
                        "whartonto.auth.local.ldap.read-timeout=8s",
                        "whartonto.auth.local.ldap.pool-enabled=true")
                .run(context -> {
                    AuthProperties.Local.Ldap ldap =
                            context.getBean(AuthProperties.class).getLocal().getLdap();

                    assertThat(ldap.isEnabled()).isTrue();
                    assertThat(ldap.getUrl()).isEqualTo("ldaps://directory.example.org:636");
                    assertThat(ldap.getBaseDn()).isEqualTo("ou=people,dc=example,dc=org");
                    assertThat(ldap.getBindDn()).isEqualTo("cn=whartonto,ou=services,dc=example,dc=org");
                    assertThat(ldap.getBindPassword()).isEqualTo("secret");
                    assertThat(ldap.getSearchFilter())
                            .isEqualTo("(&(objectClass=person)(sAMAccountName={0}))");
                    assertThat(ldap.isJitProvisioningEnabled()).isFalse();
                    assertThat(ldap.getJitDefaultRole()).isEqualTo(SystemRole.USER);
                    assertThat(ldap.getConnectTimeout()).isEqualTo(Duration.ofSeconds(3));
                    assertThat(ldap.getReadTimeout()).isEqualTo(Duration.ofSeconds(8));
                    assertThat(ldap.isPoolEnabled()).isTrue();
                });
    }

    @Test
    void ldapBackendDefaultsToDisabled() {
        contextRunner.run(context -> {
            AuthProperties.Local.Ldap ldap = context.getBean(AuthProperties.class).getLocal().getLdap();
            assertThat(ldap.isEnabled()).isFalse();
            assertThat(ldap.isJitProvisioningEnabled()).isTrue();
            assertThat(ldap.getJitDefaultRole()).isEqualTo(SystemRole.USER);
            assertThat(ldap.getSearchFilter()).isEqualTo("(&(objectClass=person)(uid={0}))");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AuthProperties.class)
    static class TestConfiguration {
    }
}
