package com.mgdaas.whartonto.identity.ldap;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.auth.CredentialSource;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Just-in-time provisioning of directory users (WHONTO-104): find an existing
 * LDAP identity row and refresh it, or create user_account + user_identity +
 * system_role_assignment atomically. Each attempt runs in its own transaction
 * so a unique-violation rollback does not poison the retry (PostgreSQL
 * aborted-tx rule).
 */
@Service
public class LdapProvisioningService implements LdapProvisioningSupport {
    private final AuthIdentityMapper authIdentityMapper;
    private final UserAccountMapper userAccountMapper;
    private final AuthProperties properties;
    private final TransactionTemplate transactionTemplate;

    public LdapProvisioningService(
            AuthIdentityMapper authIdentityMapper,
            UserAccountMapper userAccountMapper,
            AuthProperties properties,
            PlatformTransactionManager transactionManager
    ) {
        this.authIdentityMapper = authIdentityMapper;
        this.userAccountMapper = userAccountMapper;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public AuthenticatedPrincipal provision(LdapDirectoryUser directoryUser) {
        try {
            return provisionInNewTransaction(directoryUser);
        } catch (DataIntegrityViolationException firstConflict) {
            try {
                return provisionInNewTransaction(directoryUser);
            } catch (DataIntegrityViolationException secondConflict) {
                throw new AppException("AUTH_LDAP_IDENTITY_CONFLICT",
                        "Unable to provision LDAP principal after retry");
            }
        }
    }

    private AuthenticatedPrincipal provisionInNewTransaction(LdapDirectoryUser directoryUser) {
        return Optional.ofNullable(
                transactionTemplate.execute(status -> provisionOnce(directoryUser)))
                .orElseThrow(() -> new IllegalStateException("provisionOnce returned null"));
    }

    private AuthenticatedPrincipal provisionOnce(LdapDirectoryUser directoryUser) {
        return authIdentityMapper.findActiveLdapIdentity(directoryUser.loginName())
                .map(this::syncExisting)
                .orElseGet(() -> createJit(directoryUser));
    }

    private AuthenticatedPrincipal syncExisting(com.mgdaas.whartonto.identity.model.LdapIdentityView identity) {
        UserAccount user = userAccountMapper.findActiveById(identity.userId())
                .orElseThrow(() -> new AppException("AUTH_UNAUTHORIZED",
                        "LDAP identity is linked to an inactive or missing user"));

        LocalDateTime now = LocalDateTime.now();
        if (identity.loginName() != null && !identity.loginName().isBlank()) {
            user.setUsername(identity.loginName());
        }
        user.setUpdatedAt(now);
        userAccountMapper.updateProfile(user);

        // Keep the role aligned with the configured admin list: a login moved
        // into admin-logins is promoted, one removed from it falls back to the
        // LDAP role row / jit-default-role.
        SystemRole assignedRole = resolveRole(identity.loginName());
        authIdentityMapper.upsertLdapRole(user.getId(), assignedRole.name());
        user.setSystemRole(assignedRole.name());
        authIdentityMapper.touchLdapIdentityLogin(identity.identityId());
        return new AuthenticatedPrincipal(user, assignedRole, CredentialSource.LDAP);
    }

    private AuthenticatedPrincipal createJit(LdapDirectoryUser directoryUser) {
        SystemRole assignedRole = resolveRole(directoryUser.loginName());
        UUID userId = UUID.randomUUID();
        UUID identityId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        UserAccount user = new UserAccount();
        user.setId(userId);
        user.setUsername(directoryUser.loginName());
        user.setDisplayName(resolveDisplayName(directoryUser));
        user.setEmail(directoryUser.email());
        user.setPasswordHash(null);
        user.setTokenVersion(0);
        user.setSecurityVersion(0);
        user.setStatus("ACTIVE");
        user.setSystemRole(assignedRole.name());
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userAccountMapper.insertProvisionedUser(user);

        authIdentityMapper.insertLdapIdentity(identityId, userId, directoryUser.loginName(),
                directoryUser.distinguishedName());
        authIdentityMapper.upsertLdapRole(userId, assignedRole.name());
        authIdentityMapper.touchLdapIdentityLogin(identityId);

        return new AuthenticatedPrincipal(user, assignedRole, CredentialSource.LDAP);
    }

    /**
     * Directory logins listed in whartonto.auth.local.ldap.admin-logins are
     * granted SYSTEM_ADMIN; everyone else gets jit-default-role.
     */
    private SystemRole resolveRole(String loginName) {
        java.util.List<String> admins = properties.getLocal().getLdap().adminLoginList();
        if (loginName != null && admins.contains(loginName)) {
            return SystemRole.SYSTEM_ADMIN;
        }
        return properties.getLocal().getLdap().getJitDefaultRole();
    }

    private static String resolveDisplayName(LdapDirectoryUser directoryUser) {
        if (directoryUser.displayName() != null) {
            return directoryUser.displayName();
        }
        if (directoryUser.email() != null) {
            return directoryUser.email();
        }
        return directoryUser.loginName();
    }
}
