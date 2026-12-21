package com.mgdaas.whartonto.identity.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.api.ChangePasswordRequest;
import com.mgdaas.whartonto.identity.api.MeResponse;
import com.mgdaas.whartonto.identity.api.UpdateProfileRequest;
import com.mgdaas.whartonto.identity.api.UserSummary;
import com.mgdaas.whartonto.identity.api.WhoamiResponse;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.security.SystemPermissionPolicy;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import com.mgdaas.whartonto.project.api.ProjectAccessSummary;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class AuthService {
    private static final int MAX_AVATAR_URL_LENGTH = 1_500_000;
    private static final Pattern AVATAR_DATA_URL_PATTERN = Pattern.compile(
            "^data:image/(png|jpeg|webp);base64,[A-Za-z0-9+/=\\r\\n]+$",
            Pattern.CASE_INSENSITIVE
    );

    private final UserAccountMapper userAccountMapper;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final AuditEventService auditEventService;
    private final AuthIdentityMapper identityMapper;
    private final SystemEntitlementResolver entitlementResolver;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionService sessionService;

    public AuthService(
            UserAccountMapper userAccountMapper,
            ProjectAuthorizationService projectAuthorizationService,
            AuditEventService auditEventService,
            AuthIdentityMapper identityMapper,
            SystemEntitlementResolver entitlementResolver,
            PasswordEncoder passwordEncoder,
            AuthSessionService sessionService
    ) {
        this.userAccountMapper = userAccountMapper;
        this.projectAuthorizationService = projectAuthorizationService;
        this.auditEventService = auditEventService;
        this.identityMapper = identityMapper;
        this.entitlementResolver = entitlementResolver;
        this.passwordEncoder = passwordEncoder;
        this.sessionService = sessionService;
    }

    public MeResponse describeSession(UserAccount user, SystemRole systemRole) {
        return new MeResponse(
                UserSummary.from(user),
                systemRole,
                systemPermissionsFor(systemRole),
                projectAuthorizationService.listAccessSummaries(user.getId())
        );
    }

    public MeResponse me() {
        var currentUser = CurrentUserContext.requireCurrent();
        UUID userId = currentUser.id();
        UserAccount user = userAccountMapper.findActiveById(userId)
                .orElseThrow(() -> new AppException("AUTH_UNAUTHORIZED", "Current user not found"));
        SystemRole systemRole = entitlementResolver.resolve(userId, currentUser.authStrategy());
        return new MeResponse(
                UserSummary.from(user),
                systemRole,
                systemPermissionsFor(systemRole),
                projectAuthorizationService.listAccessSummaries(userId)
        );
    }

    /**
     * identity.whoami MCP 工具：当前凭证身份自省。
     * 与 me() 的差异：不含项目访问列表（project.list 已覆盖，保持轻量），
     * 额外返回凭证上下文（authStrategy/scopeConstrained/tokenScopes）供 Agent 诊断 scope 门禁。
     */
    public WhoamiResponse whoami() {
        var currentUser = CurrentUserContext.requireCurrent();
        UUID userId = currentUser.id();
        UserAccount user = userAccountMapper.findActiveById(userId)
                .orElseThrow(() -> new AppException("AUTH_UNAUTHORIZED", "Current user not found"));
        SystemRole systemRole = entitlementResolver.resolve(userId, currentUser.authStrategy());
        return new WhoamiResponse(
                UserSummary.from(user),
                systemRole.name(),
                systemPermissionsFor(systemRole).stream().map(Enum::name).toList(),
                currentUser.authStrategy().name(),
                currentUser.isScopeConstrained(),
                currentUser.maybeTokenScopes().map(scopes -> List.copyOf(scopes)).orElse(null)
        );
    }

    @Transactional
    public UserSummary updateProfile(UpdateProfileRequest request) {
        UUID userId = CurrentUserContext.requireUserId();
        UserAccount user = userAccountMapper.findActiveById(userId)
                .orElseThrow(() -> new AppException("AUTH_UNAUTHORIZED", "Current user not found"));
        user.setDisplayName(request.displayName());
        user.setEmail(blankToNull(request.email()));
        user.setAvatarUrl(normalizeAvatarUrl(request.avatarUrl()));
        user.setUpdatedAt(LocalDateTime.now());

        int updated = userAccountMapper.updateProfile(user);
        if (updated == 0) {
            throw new AppException("AUTH_UNAUTHORIZED", "Current user not found");
        }
        auditEventService.record(null, userId, "PROFILE_UPDATED", "user_account", userId.toString(), "{\"username\":\"" + user.getUsername() + "\"}");
        return UserSummary.from(user);
    }

    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        var currentUser = CurrentUserContext.requireCurrent();
        UUID userId = currentUser.id();
        if (currentUser.authStrategy() != com.mgdaas.whartonto.identity.auth.AuthStrategyType.LOCAL) {
            throw new AppException(
                    "AUTH_PASSWORD_CHANGE_UNSUPPORTED",
                    "Password changes are only available for local authentication");
        }
        LocalIdentityView identity = identityMapper.findActiveLocalIdentity(currentUser.username())
                .filter(candidate -> candidate.userId().equals(userId))
                .orElseThrow(() -> new AppException(
                        "AUTH_PASSWORD_RESET_REQUIRED", "A local password reset is required"));
        verifyCurrentPassword(identity, request.currentPassword());

        int credentialUpdated = identityMapper.updateCredential(
                identity.identityId(), passwordEncoder.encode(request.newPassword()), "ARGON2ID", false);
        if (credentialUpdated != 1) {
            throw new AppException("AUTH_PASSWORD_UPDATE_FAILED", "Unable to update local password");
        }
        int securityVersionUpdated = identityMapper.incrementSecurityVersion(userId);
        int legacyVersionUpdated = userAccountMapper.incrementLegacyTokenVersion(userId);
        if (securityVersionUpdated != 1 || legacyVersionUpdated != 1) {
            throw new AppException("AUTH_PASSWORD_UPDATE_FAILED", "Unable to update local password");
        }
        sessionService.revokeUserSessions(userId, "PASSWORD_CHANGED");
        auditEventService.record(null, userId, "PASSWORD_CHANGED", "user_account", userId.toString(), "{\"username\":\"" + currentUser.username() + "\"}");
    }

    private List<SystemPermission> systemPermissionsFor(SystemRole systemRole) {
        return SystemPermissionPolicy.permissionsFor(systemRole).stream()
                .sorted()
                .toList();
    }

    private void verifyCurrentPassword(LocalIdentityView identity, String rawPassword) {
        // 先校验旧密码：错误时统一返回 invalid，不因 force_change 状态泄露账号信息。
        String storedHash = identity.passwordHash();
        boolean matches;
        if (storedHash != null && storedHash.startsWith("$argon2id$")) {
            matches = rawPassword != null && passwordEncoder.matches(rawPassword, storedHash);
        } else if (storedHash != null && storedHash.startsWith("{noop}")) {
            matches = constantTimeEquals(storedHash.substring("{noop}".length()), rawPassword);
        } else if (storedHash != null && !storedHash.isBlank()) {
            matches = constantTimeEquals(storedHash, rawPassword);
        } else {
            matches = false;
        }
        if (!matches) {
            throw new AppException("AUTH_CURRENT_PASSWORD_INVALID", "Current password is incorrect");
        }
        // 旧密码正确但被标记强制改密：此时仍允许用户完成自助改密以解除锁定。
        // （此分支当前不可达——force_change 用户登录即被拒、无法到达改密接口；
        // 保留防御性检查，等受限会话方案落地后它将成为主路径。）
        if (identity.forceChange()) {
            throw new AppException("AUTH_PASSWORD_RESET_REQUIRED", "A password reset is required");
        }
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private String normalizeAvatarUrl(String value) {
        String avatarUrl = blankToNull(value);
        if (avatarUrl == null) {
            return null;
        }
        if (avatarUrl.length() > MAX_AVATAR_URL_LENGTH) {
            throw new AppException("AUTH_AVATAR_TOO_LARGE", "Avatar image is too large");
        }
        if (!AVATAR_DATA_URL_PATTERN.matcher(avatarUrl).matches()) {
            throw new AppException("AUTH_AVATAR_INVALID", "Avatar image must be a PNG, JPEG, or WebP data URL");
        }
        return avatarUrl;
    }
}
