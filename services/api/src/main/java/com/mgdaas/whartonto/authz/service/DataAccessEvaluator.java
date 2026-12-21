package com.mgdaas.whartonto.authz.service;

import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.MemberDataGrant;
import com.mgdaas.whartonto.authz.model.MemberMarkingClearance;
import com.mgdaas.whartonto.authz.model.SecurityMarking;
import com.mgdaas.whartonto.project.model.ProjectRole;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WHONTO-38 数据访问判定核心：为 (project, user) 装载 DataAccessProfile。
 *
 * 两条 unrestricted 直通：
 *  1. PROJECT_ADMIN 角色；
 *  2. 项目零配置（marking/grant/clearance 三类行数均为 0）。
 * 其余情况装载全目录 marking、用户 clearance、四类 deny 授权，并以 30s TTL 缓存。
 */
@Service
public class DataAccessEvaluator {
    static final long CACHE_TTL_MILLIS = 30_000;

    private final DataPermissionMapper mapper;
    private final ProjectAuthorizationService projectAuthorization;
    private final Map<UUID, Map<UUID, CachedProfile>> cache = new ConcurrentHashMap<>();

    private record CachedProfile(DataAccessProfile profile, long loadedAt) {}

    public DataAccessEvaluator(DataPermissionMapper mapper,
                               ProjectAuthorizationService projectAuthorization) {
        this.mapper = mapper;
        this.projectAuthorization = projectAuthorization;
    }

    @Transactional(readOnly = true)
    public DataAccessProfile profile(UUID projectId, UUID userId) {
        Map<UUID, CachedProfile> projectCache = cache.computeIfAbsent(projectId, ignored -> new ConcurrentHashMap<>());
        CachedProfile cached = projectCache.get(userId);
        if (cached != null && System.currentTimeMillis() - cached.loadedAt() < CACHE_TTL_MILLIS) {
            return cached.profile();
        }

        DataAccessProfile loaded = loadProfile(projectId, userId);
        projectCache.put(userId, new CachedProfile(loaded, System.currentTimeMillis()));
        return loaded;
    }

    public void evictProject(UUID projectId) {
        cache.remove(projectId);
    }

    private DataAccessProfile loadProfile(UUID projectId, UUID userId) {
        // 1) PROJECT_ADMIN 直通（不查授权行，配置再多也不受限）
        if (projectAuthorization.roleFor(projectId, userId) == ProjectRole.PROJECT_ADMIN) {
            return DataAccessProfile.unrestrictedProfile();
        }

        // 2) 项目零配置直通：三类行数均为 0 时任何成员都 unrestricted
        if (mapper.countMarkingsByProject(projectId) == 0
                && mapper.countGrantsByProject(projectId) == 0
                && mapper.countClearancesByProject(projectId) == 0) {
            return DataAccessProfile.unrestrictedProfile();
        }

        // 3) 正常装载：全目录 marking + clearance + 四类 deny 授权
        Set<UUID> allMarkingIds = new HashSet<>();
        for (SecurityMarking marking : mapper.findMarkingsByProject(projectId)) {
            allMarkingIds.add(marking.getId());
        }

        Set<UUID> accessibleMarkingIds = new HashSet<>();
        for (MemberMarkingClearance clearance : mapper.findClearancesByProjectAndUser(projectId, userId)) {
            // 防御：clearance 可能指向已删除的 marking（H2 镜像无外键），只保留目录内的
            if (allMarkingIds.contains(clearance.getMarkingId())) {
                accessibleMarkingIds.add(clearance.getMarkingId());
            }
        }

        Set<UUID> objectTypeDenies = new HashSet<>();
        Set<UUID> propertyViewDenies = new HashSet<>();
        Set<UUID> propertyEditDenies = new HashSet<>();
        Set<UUID> actionApplyDenies = new HashSet<>();
        for (MemberDataGrant grant : mapper.findGrantsByProjectAndUser(projectId, userId)) {
            if (grant.getObjectTypeId() == null && grant.getPropertyId() == null && grant.getActionTypeId() == null) {
                continue;
            }
            switch (grant.getGrantType() == null ? "" : grant.getGrantType()) {
                case "OBJECT_TYPE_DENY" -> {
                    if (grant.getObjectTypeId() != null) {
                        objectTypeDenies.add(grant.getObjectTypeId());
                    }
                }
                case "PROPERTY_VIEW_DENY" -> {
                    if (grant.getPropertyId() != null) {
                        propertyViewDenies.add(grant.getPropertyId());
                    }
                }
                case "PROPERTY_EDIT_DENY" -> {
                    if (grant.getPropertyId() != null) {
                        propertyEditDenies.add(grant.getPropertyId());
                    }
                }
                case "ACTION_APPLY_DENY" -> {
                    if (grant.getActionTypeId() != null) {
                        actionApplyDenies.add(grant.getActionTypeId());
                    }
                }
                default -> {
                    // H2 镜像无 CHECK 约束：未知 grant_type 忽略（防御）
                }
            }
        }

        // 4) PROPERTY_VIEW_DENY 的 code 并集：联查 ontology_property，缺行跳过
        Set<String> propertyViewDenyCodes = new HashSet<>(mapper.findPropertyViewDenyCodes(projectId, userId));

        return new DataAccessProfile(
                false,
                Set.copyOf(accessibleMarkingIds),
                Set.copyOf(allMarkingIds),
                Set.copyOf(objectTypeDenies),
                Set.copyOf(propertyViewDenies),
                Set.copyOf(propertyViewDenyCodes),
                Set.copyOf(propertyEditDenies),
                Set.copyOf(actionApplyDenies)
        );
    }
}
