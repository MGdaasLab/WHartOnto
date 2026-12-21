package com.mgdaas.whartonto.identity.config;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.model.SystemRole;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "whartonto.auth")
public class AuthProperties {
    private AuthStrategyType strategy = AuthStrategyType.LOCAL;
    private Session session = new Session();
    private Local local = new Local();

    public AuthStrategyType getStrategy() {
        return strategy;
    }

    public void setStrategy(AuthStrategyType strategy) {
        this.strategy = strategy;
    }

    public Session getSession() {
        return session;
    }

    public void setSession(Session session) {
        this.session = session;
    }

    public Local getLocal() {
        return local;
    }

    public void setLocal(Local local) {
        this.local = local;
    }

    public static class Session {
        private String store = "redis";
        private Duration idleTimeout = Duration.ofMinutes(30);
        private Duration absoluteTimeout = Duration.ofHours(8);
        private boolean cookieSecure = true;

        public String getStore() {
            return store;
        }

        public void setStore(String store) {
            this.store = store;
        }

        public Duration getIdleTimeout() {
            return idleTimeout;
        }

        public void setIdleTimeout(Duration idleTimeout) {
            this.idleTimeout = idleTimeout;
        }

        public Duration getAbsoluteTimeout() {
            return absoluteTimeout;
        }

        public void setAbsoluteTimeout(Duration absoluteTimeout) {
            this.absoluteTimeout = absoluteTimeout;
        }

        public boolean isCookieSecure() {
            return cookieSecure;
        }

        public void setCookieSecure(boolean cookieSecure) {
            this.cookieSecure = cookieSecure;
        }
    }

    public static class Local {
        private String passwordAlgorithm = "ARGON2ID";
        private Ldap ldap = new Ldap();

        public String getPasswordAlgorithm() {
            return passwordAlgorithm;
        }

        public void setPasswordAlgorithm(String passwordAlgorithm) {
            this.passwordAlgorithm = passwordAlgorithm;
        }

        public Ldap getLdap() {
            return ldap;
        }

        public void setLdap(Ldap ldap) {
            this.ldap = ldap == null ? new Ldap() : ldap;
        }

        /**
         * Optional LDAP directory backend for password verification under the
         * LOCAL strategy (WHONTO-104). Users with a local credential row still
         * authenticate against it; directory users bind via LDAP and can be
         * provisioned just-in-time.
         */
        public static class Ldap {
            private boolean enabled;
            private String url;
            private String baseDn;
            private String bindDn;
            private String bindPassword;
            /** Filter with {0} as the login-name placeholder, e.g. (&amp;(objectClass=person)(uid={0})). */
            private String searchFilter = "(&(objectClass=person)(uid={0}))";
            private boolean jitProvisioningEnabled = true;
            /** System role assigned to just-in-time provisioned directory users. */
            private SystemRole jitDefaultRole = SystemRole.USER;
            /**
             * Comma-separated directory logins granted SYSTEM_ADMIN regardless of
             * jit-default-role (WHONTO-104). Kept as a plain string so a single
             * environment variable can drive it — relaxed binding maps lists
             * only from indexed names (_0, _1, ...).
             */
            private String adminLogins = "";
            private Duration connectTimeout = Duration.ofSeconds(5);
            private Duration readTimeout = Duration.ofSeconds(10);
            private boolean poolEnabled;
            private boolean skipTlsVerification;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public String getUrl() {
                return url;
            }

            public void setUrl(String url) {
                this.url = url;
            }

            public String getBaseDn() {
                return baseDn;
            }

            public void setBaseDn(String baseDn) {
                this.baseDn = baseDn;
            }

            public String getBindDn() {
                return bindDn;
            }

            public void setBindDn(String bindDn) {
                this.bindDn = bindDn;
            }

            public String getBindPassword() {
                return bindPassword;
            }

            public void setBindPassword(String bindPassword) {
                this.bindPassword = bindPassword;
            }

            public String getSearchFilter() {
                return searchFilter;
            }

            public void setSearchFilter(String searchFilter) {
                this.searchFilter = searchFilter;
            }

            public boolean isJitProvisioningEnabled() {
                return jitProvisioningEnabled;
            }

            public void setJitProvisioningEnabled(boolean jitProvisioningEnabled) {
                this.jitProvisioningEnabled = jitProvisioningEnabled;
            }

            public SystemRole getJitDefaultRole() {
                return jitDefaultRole;
            }

            public void setJitDefaultRole(SystemRole jitDefaultRole) {
                this.jitDefaultRole = jitDefaultRole;
            }

            public String getAdminLogins() {
                return adminLogins;
            }

            public void setAdminLogins(String adminLogins) {
                this.adminLogins = adminLogins == null ? "" : adminLogins;
            }

            /** The configured admin logins, trimmed, blank entries dropped. */
            public java.util.List<String> adminLoginList() {
                if (adminLogins == null || adminLogins.isBlank()) {
                    return java.util.List.of();
                }
                return java.util.Arrays.stream(adminLogins.split(","))
                        .map(String::trim)
                        .filter(entry -> !entry.isEmpty())
                        .toList();
            }

            public Duration getConnectTimeout() {
                return connectTimeout;
            }

            public void setConnectTimeout(Duration connectTimeout) {
                this.connectTimeout = connectTimeout;
            }

            public Duration getReadTimeout() {
                return readTimeout;
            }

            public void setReadTimeout(Duration readTimeout) {
                this.readTimeout = readTimeout;
            }

            public boolean isPoolEnabled() {
                return poolEnabled;
            }

            public void setPoolEnabled(boolean poolEnabled) {
                this.poolEnabled = poolEnabled;
            }

            public boolean isSkipTlsVerification() {
                return skipTlsVerification;
            }

            public void setSkipTlsVerification(boolean skipTlsVerification) {
                this.skipTlsVerification = skipTlsVerification;
            }
        }
    }
}
