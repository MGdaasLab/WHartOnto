package com.mgdaas.whartonto.identity.auth;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.LoginRequest;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.ldap.LdapBindAuthenticationSupport;
import com.mgdaas.whartonto.identity.ldap.LdapDirectoryUser;
import com.mgdaas.whartonto.identity.ldap.LdapProvisioningSupport;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Authenticates a deployment's local identities and upgrades legacy hashes on
 * success. When the optional LDAP directory backend (WHONTO-104) is enabled,
 * logins without a local credential row fall back to an LDAP bind and are
 * provisioned just-in-time; local credentials always win when present.
 */
@Component
public class LocalAuthenticationStrategy implements AuthenticationStrategy {
    private static final String ARGON2ID = "ARGON2ID";

    private final AuthIdentityMapper identityMapper;
    private final UserAccountMapper userAccountMapper;
    private final PasswordEncoder passwordEncoder;
    private final LdapBindAuthenticationSupport ldapBindSupport;
    private final LdapProvisioningSupport ldapProvisioningSupport;
    private final AuthProperties properties;

    public LocalAuthenticationStrategy(
            AuthIdentityMapper identityMapper,
            UserAccountMapper userAccountMapper,
            PasswordEncoder passwordEncoder,
            LdapBindAuthenticationSupport ldapBindSupport,
            LdapProvisioningSupport ldapProvisioningSupport,
            AuthProperties properties
    ) {
        this.identityMapper = identityMapper;
        this.userAccountMapper = userAccountMapper;
        this.passwordEncoder = passwordEncoder;
        this.ldapBindSupport = ldapBindSupport;
        this.ldapProvisioningSupport = ldapProvisioningSupport;
        this.properties = properties;
    }

    @Override
    public AuthStrategyType type() {
        return AuthStrategyType.LOCAL;
    }

    @Override
    public AuthenticatedPrincipal authenticate(LoginRequest request) {
        Optional<LocalIdentityView> localIdentity =
                identityMapper.findActiveLocalIdentity(request.username());
        if (localIdentity.isPresent()) {
            return authenticateLocal(localIdentity.get(), request);
        }
        return authenticateViaLdap(request);
    }

    private AuthenticatedPrincipal authenticateLocal(LocalIdentityView identity, LoginRequest request) {
        // 密码校验放在最前：凭据错误时统一返回 invalid credentials，不因
        // force_change/RESET_REQUIRED 状态泄露「该用户名存在且被要求重置」的信息。
        if (!matches(identity.passwordHash(), request.password())) {
            throw invalidCredentials();
        }

        // 密码正确才提示需要重置：合法用户得到明确指引，攻击者无法借此探测账号状态。
        if (identity.forceChange()) {
            throw passwordResetRequired();
        }

        if (!isArgon2id(identity.passwordHash())) {
            upgrade(identity, request.password());
        }

        UserAccount user = userAccountMapper.findActiveById(identity.userId())
                .orElseThrow(this::invalidCredentials);
        return new AuthenticatedPrincipal(user, parseRole(identity.systemRole()));
    }

    private AuthenticatedPrincipal authenticateViaLdap(LoginRequest request) {
        AuthProperties.Local.Ldap ldap = properties.getLocal().getLdap();
        if (ldapBindSupport == null || !ldapBindSupport.enabled(ldap)) {
            throw invalidCredentials();
        }
        Optional<LdapDirectoryUser> directoryUser =
                ldapBindSupport.bind(request.username(), request.password(), ldap);
        if (directoryUser.isEmpty()) {
            throw invalidCredentials();
        }
        if (ldap.isJitProvisioningEnabled()) {
            AuthenticatedPrincipal provisioned = ldapProvisioningSupport.provision(directoryUser.get());
            return new AuthenticatedPrincipal(
                    provisioned.user(), provisioned.systemRole(), CredentialSource.LDAP);
        }
        throw new AppException("AUTH_LDAP_USER_NOT_PROVISIONED",
                "Directory user has no local account and JIT provisioning is disabled");
    }

    public String encode(String rawPassword) {
        return passwordEncoder.encode(rawPassword);
    }

    /** Verifies a local credential for password lifecycle operations without a username fallback. */
    public void verify(LocalIdentityView identity, String rawPassword) {
        if (identity == null || !matches(identity.passwordHash(), rawPassword)) {
            throw new AppException("AUTH_CURRENT_PASSWORD_INVALID", "Current password is incorrect");
        }
        if (identity.forceChange()) {
            throw passwordResetRequired();
        }
    }

    private boolean matches(String storedHash, String rawPassword) {
        if (rawPassword == null || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        if (storedHash.startsWith("{noop}")) {
            return constantTimeEquals(storedHash.substring("{noop}".length()), rawPassword);
        }
        if (isArgon2id(storedHash)) {
            return passwordEncoder.matches(rawPassword, storedHash);
        }
        // V28 labels unprefixed values as PLAINTEXT_LEGACY. Keep this branch only
        // for one-time migration; all successful authentication writes Argon2id.
        return constantTimeEquals(storedHash, rawPassword);
    }

    private void upgrade(LocalIdentityView identity, String rawPassword) {
        int updated = identityMapper.updateCredential(
                identity.identityId(), passwordEncoder.encode(rawPassword), ARGON2ID, false);
        if (updated != 1) {
            throw new AppException("AUTH_CREDENTIAL_UPDATE_FAILED", "Unable to upgrade local credential");
        }
    }

    private SystemRole parseRole(String role) {
        if (role == null || role.isBlank()) {
            throw new AppException("AUTH_SYSTEM_ROLE_MISSING", "No local system role is assigned");
        }
        try {
            return SystemRole.valueOf(role);
        } catch (IllegalArgumentException exception) {
            throw new AppException("INVALID_SYSTEM_ROLE", "Unsupported system role: " + role);
        }
    }

    private AppException invalidCredentials() {
        return new AppException("AUTH_INVALID_CREDENTIALS", "Invalid username or password");
    }

    private AppException passwordResetRequired() {
        return new AppException("AUTH_PASSWORD_RESET_REQUIRED", "A password reset is required");
    }

    private static boolean isArgon2id(String hash) {
        return hash != null && hash.startsWith("$argon2id$");
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }
}
