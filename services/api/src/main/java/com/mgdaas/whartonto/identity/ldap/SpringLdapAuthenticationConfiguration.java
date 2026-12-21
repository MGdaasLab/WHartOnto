package com.mgdaas.whartonto.identity.ldap;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.config.AuthProperties;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.naming.directory.DirContext;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.ldap.CommunicationException;
import org.springframework.ldap.core.DirContextOperations;
import org.springframework.ldap.core.LdapTemplate;
import org.springframework.ldap.core.support.AbstractContextMapper;
import org.springframework.ldap.core.support.LdapContextSource;
import org.springframework.ldap.query.LdapQueryBuilder;

/**
 * Spring LDAP implementation of {@link LdapAuthenticator} (WHONTO-104):
 * resolves the login name under the configured base DN with the manager (bind)
 * account, then binds as the resolved entry with the login password. Present
 * only when {@code whartonto.auth.local.ldap.enabled=true} so LDAP-disabled
 * deployments stay untouched.
 */
@Configuration
public class SpringLdapAuthenticationConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "whartonto.auth.local.ldap", name = "enabled", havingValue = "true")
    public LdapAuthenticator ldapAuthenticator(AuthProperties properties) {
        AuthProperties.Local.Ldap ldap = properties.getLocal().getLdap();
        return new SpringLdapAuthenticator(buildLdapContextSource(ldap), ldap);
    }

    /** Keeps the object graph complete when the directory backend is disabled. */
    @Bean
    @ConditionalOnProperty(prefix = "whartonto.auth.local.ldap", name = "enabled",
            havingValue = "false", matchIfMissing = true)
    public LdapAuthenticator disabledLdapAuthenticator() {
        return (loginName, password) -> {
            throw new IllegalStateException("LDAP directory backend is not enabled");
        };
    }

    static LdapContextSource buildLdapContextSource(AuthProperties.Local.Ldap ldap) {
        LdapContextSource contextSource = new LdapContextSource();
        contextSource.setUrl(ldap.getUrl());
        contextSource.setBase(ldap.getBaseDn());
        contextSource.setUserDn(ldap.getBindDn());
        contextSource.setPassword(ldap.getBindPassword());
        contextSource.setPooled(ldap.isPoolEnabled());
        Map<String, Object> environment = new java.util.HashMap<>();
        environment.put("com.sun.jndi.ldap.connect.timeout", String.valueOf(ldap.getConnectTimeout().toMillis()));
        environment.put("com.sun.jndi.ldap.read.timeout", String.valueOf(ldap.getReadTimeout().toMillis()));
        contextSource.setBaseEnvironmentProperties(environment);
        contextSource.afterPropertiesSet();
        return contextSource;
    }

    static final class SpringLdapAuthenticator implements LdapAuthenticator {
        private final LdapContextSource contextSource;
        private final AuthProperties.Local.Ldap ldap;

        SpringLdapAuthenticator(LdapContextSource contextSource, AuthProperties.Local.Ldap ldap) {
            this.contextSource = contextSource;
            this.ldap = ldap;
        }

        @Override
        public Optional<LdapDirectoryUser> authenticate(String loginName, String password) {
            if (loginName == null || loginName.isBlank() || password == null || password.isEmpty()) {
                return Optional.empty();
            }
            List<DirContextOperations> matches = search(loginName);
            if (matches.size() != 1) {
                // Zero or ambiguous entries: treat as rejected credentials.
                return Optional.empty();
            }
            DirContextOperations entry = matches.getFirst();
            // getDn() is relative to the context-source base (e.g. "cn=x,ou=People");
            // a bind principal must be the absolute DN, exactly like Spring
            // Security's BindAuthenticator (LdapUtils.prepend(dn, base)).
            String distinguishedName = entry.getNameInNamespace();
            if (!bindSucceeds(distinguishedName, password)) {
                return Optional.empty();
            }
            return Optional.of(new LdapDirectoryUser(
                    loginName,
                    distinguishedName,
                    entry.getStringAttribute("cn"),
                    entry.getStringAttribute("mail")));
        }

        private List<DirContextOperations> search(String loginName) {
            LdapTemplate template = new LdapTemplate(contextSource);
            String filter = ldap.getSearchFilter().replace("{0}", escapeLdapFilter(loginName));
            return template.search(
                    LdapQueryBuilder.query().base("").filter(filter),
                    new AbstractContextMapper<>() {
                        @Override
                        protected DirContextOperations doMapFromContext(DirContextOperations ctx) {
                            return ctx;
                        }
                    });
        }

        private boolean bindSucceeds(String distinguishedName, String password) {
            LdapContextSource userSource = new LdapContextSource();
            userSource.setUrl(ldap.getUrl());
            userSource.setBase(ldap.getBaseDn());
            userSource.setUserDn(distinguishedName);
            userSource.setPassword(password);
            userSource.setPooled(false); // never pool user binds
            userSource.setBaseEnvironmentProperties(Map.of(
                    "com.sun.jndi.ldap.connect.timeout", String.valueOf(ldap.getConnectTimeout().toMillis()),
                    "com.sun.jndi.ldap.read.timeout", String.valueOf(ldap.getReadTimeout().toMillis())));
            userSource.afterPropertiesSet();
            try {
                DirContext ctx = userSource.getContext(distinguishedName, password);
                try {
                    ctx.close();
                } catch (javax.naming.NamingException closeFailure) {
                    // A failed close after a successful bind still proves the credentials.
                }
                return true;
            } catch (org.springframework.ldap.AuthenticationException rejected) {
                return false;
            } catch (CommunicationException unreachable) {
                throw new AppException("AUTH_LDAP_UNAVAILABLE", "LDAP directory is unreachable", unreachable);
            } catch (org.springframework.ldap.NamingException infrastructure) {
                throw new AppException("AUTH_LDAP_UNAVAILABLE", "LDAP directory is unavailable", infrastructure);
            }
        }

        private static String escapeLdapFilter(String value) {
            return value.replace("\\", "\\5c").replace("*", "\\2a")
                    .replace("(", "\\28").replace(")", "\\29");
        }
    }
}
