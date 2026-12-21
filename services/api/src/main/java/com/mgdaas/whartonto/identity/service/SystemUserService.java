package com.mgdaas.whartonto.identity.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.CreateSystemUserRequest;
import com.mgdaas.whartonto.identity.api.ResetSystemUserPasswordRequest;
import com.mgdaas.whartonto.identity.api.SystemUserSummary;
import com.mgdaas.whartonto.identity.api.UpdateSystemUserRequest;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.security.SystemAuthorizationService;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class SystemUserService {
    private static final String ARGON2ID = "ARGON2ID";

    private final UserAccountMapper userAccountMapper;
    private final AuthIdentityMapper authIdentityMapper;
    private final AuthSessionService authSessionService;
    private final PasswordEncoder passwordEncoder;
    private final SystemAuthorizationService systemAuthorizationService;
    private final AuditEventService auditEventService;

    public SystemUserService(
            UserAccountMapper userAccountMapper,
            AuthIdentityMapper authIdentityMapper,
            AuthSessionService authSessionService,
            PasswordEncoder passwordEncoder,
            SystemAuthorizationService systemAuthorizationService,
            AuditEventService auditEventService
    ) {
        this.userAccountMapper = userAccountMapper;
        this.authIdentityMapper = authIdentityMapper;
        this.authSessionService = authSessionService;
        this.passwordEncoder = passwordEncoder;
        this.systemAuthorizationService = systemAuthorizationService;
        this.auditEventService = auditEventService;
    }

    public List<SystemUserSummary> listUsers() {
        systemAuthorizationService.requirePermission(SystemPermission.SYSTEM_USER_READ);
        Set<UUID> withLocalCredential = new HashSet<>(
                authIdentityMapper.findUserIdsWithActiveLocalCredential());
        return userAccountMapper.findAll().stream()
                .map(user -> SystemUserSummary.from(user, withLocalCredential.contains(user.getId())))
                .toList();
    }

    @Transactional
    public SystemUserSummary createUser(CreateSystemUserRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        systemAuthorizationService.requirePermission(SystemPermission.SYSTEM_USER_MANAGE);
        userAccountMapper.findByUsername(request.username()).ifPresent(existing -> {
            throw new AppException("SYSTEM_USERNAME_EXISTS", "Username already exists");
        });

        SystemRole role = systemAuthorizationService.parseRole(request.systemRole());
        LocalDateTime now = LocalDateTime.now();
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID());
        user.setUsername(request.username());
        user.setDisplayName(request.displayName());
        user.setEmail(blankToNull(request.email()));
        user.setPasswordHash(null);
        user.setStatus("ACTIVE");
        user.setSystemRole(role.name());
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userAccountMapper.insert(user);

        UUID identityId = UUID.nameUUIDFromBytes(
                ("local:" + user.getId()).getBytes(StandardCharsets.UTF_8));
        authIdentityMapper.insertLocalIdentity(identityId, user.getId(), user.getUsername());
        authIdentityMapper.insertLocalCredential(
                identityId, passwordEncoder.encode(request.password()), ARGON2ID);
        authIdentityMapper.upsertLocalRole(user.getId(), role.name());

        auditEventService.record(
                null,
                actorId,
                "SYSTEM_USER_CREATED",
                "user_account",
                user.getId().toString(),
                "{\"username\":\"" + user.getUsername() + "\",\"systemRole\":\"" + role.name() + "\"}");
        return SystemUserSummary.from(user, true);
    }

    @Transactional
    public SystemUserSummary updateUser(UUID userId, UpdateSystemUserRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        systemAuthorizationService.requirePermission(SystemPermission.SYSTEM_USER_MANAGE);
        UserAccount user = userAccountMapper.findById(userId)
                .orElseThrow(() -> new AppException("SYSTEM_USER_NOT_FOUND", "System user not found"));

        SystemRole role = systemAuthorizationService.parseRole(request.systemRole());
        String status = parseStatus(request.status());
        String previousStatus = user.getStatus();
        String previousRole = user.getSystemRole();

        user.setDisplayName(request.displayName());
        user.setEmail(blankToNull(request.email()));
        user.setStatus(status);
        user.setSystemRole(role.name());
        user.setUpdatedAt(LocalDateTime.now());

        int updated = userAccountMapper.updateSystemUser(user);
        if (updated == 0) {
            throw new AppException("SYSTEM_USER_NOT_FOUND", "System user not found");
        }
        authIdentityMapper.upsertLocalRole(userId, role.name());

        boolean disabled = "DISABLED".equals(status) && !"DISABLED".equals(previousStatus);
        boolean roleChanged = !Objects.equals(role.name(), previousRole);
        if (disabled) {
            authIdentityMapper.incrementSecurityVersion(userId);
            authSessionService.revokeUserSessions(userId, "USER_DISABLED");
        } else if (roleChanged) {
            authIdentityMapper.incrementSecurityVersion(userId);
            authSessionService.revokeUserSessions(userId, "SYSTEM_ROLE_CHANGED");
        }

        auditEventService.record(
                null,
                actorId,
                "SYSTEM_USER_UPDATED",
                "user_account",
                user.getId().toString(),
                "{\"status\":\"" + status + "\",\"systemRole\":\"" + role.name() + "\"}");
        boolean hasLocalCredential = authIdentityMapper.findActiveLocalIdentityByUserId(userId).isPresent();
        return SystemUserSummary.from(user, hasLocalCredential);
    }

    @Transactional
    public void resetPassword(UUID userId, ResetSystemUserPasswordRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        systemAuthorizationService.requirePermission(SystemPermission.SYSTEM_USER_MANAGE);
        UserAccount user = userAccountMapper.findById(userId)
                .orElseThrow(() -> new AppException("SYSTEM_USER_NOT_FOUND", "System user not found"));

        // LDAP 目录用户没有本地凭据行，无法走本地密码重置。
        LocalIdentityView identity = authIdentityMapper.findActiveLocalIdentityByUserId(userId)
                .orElseThrow(() -> new AppException(
                        "SYSTEM_USER_LOCAL_IDENTITY_NOT_FOUND",
                        "User has no active local credential to reset"));

        int credentialUpdated = authIdentityMapper.updateCredential(
                identity.identityId(), passwordEncoder.encode(request.newPassword()), ARGON2ID, false);
        if (credentialUpdated != 1) {
            throw new AppException("AUTH_PASSWORD_UPDATE_FAILED", "Unable to reset local password");
        }
        // 重置视为安全变更：作废旧会话，防止凭据被替换后旧会话仍存活。
        int securityVersionUpdated = authIdentityMapper.incrementSecurityVersion(userId);
        int legacyVersionUpdated = userAccountMapper.incrementLegacyTokenVersion(userId);
        if (securityVersionUpdated != 1 || legacyVersionUpdated != 1) {
            throw new AppException("AUTH_PASSWORD_UPDATE_FAILED", "Unable to reset local password");
        }
        authSessionService.revokeUserSessions(userId, "PASSWORD_RESET_BY_ADMIN");
        auditEventService.record(
                null,
                actorId,
                "SYSTEM_USER_PASSWORD_RESET",
                "user_account",
                user.getId().toString(),
                "{\"username\":\"" + user.getUsername() + "\"}");
    }

    private String parseStatus(String statusText) {
        String normalized = statusText.toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"DISABLED".equals(normalized)) {
            throw new AppException("INVALID_USER_STATUS", "Unsupported user status: " + statusText);
        }
        return normalized;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
