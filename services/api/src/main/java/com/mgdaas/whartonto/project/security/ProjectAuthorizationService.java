package com.mgdaas.whartonto.project.security;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.api.ProjectAccessSummary;
import com.mgdaas.whartonto.project.mapper.ProjectMapper;
import com.mgdaas.whartonto.project.model.Project;
import com.mgdaas.whartonto.project.model.ProjectMember;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ProjectAuthorizationService {
    private final ProjectMapper projectMapper;

    public ProjectAuthorizationService(ProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    public List<ProjectAccessSummary> listAccessSummaries(UUID userId) {
        return projectMapper.findProjectsByUserId(userId).stream()
                .map(project -> describeAccess(project, userId))
                .sorted(Comparator.comparing(ProjectAccessSummary::id))
                .toList();
    }

    public ProjectAccessSummary describeAccess(Project project, UUID userId) {
        ProjectRole role = roleFor(project.getId(), userId);
        List<ProjectPermission> permissions = ProjectPermissionPolicy.permissionsFor(role).stream()
                .sorted(Comparator.comparing(Enum::name))
                .toList();
        return ProjectAccessSummary.from(project, role, permissions);
    }

    public void requirePermission(UUID projectId, ProjectPermission permission) {
        UUID userId = CurrentUserContext.requireUserId();
        Project project = projectMapper.findProjectById(projectId)
                .orElseThrow(() -> new AppException("PROJECT_NOT_FOUND", "Project not found"));
        if (!"ACTIVE".equals(project.getStatus())) {
            throw new AppException("PROJECT_NOT_FOUND", "Project not found");
        }
        ProjectRole role = roleFor(projectId, userId);
        if (!ProjectPermissionPolicy.allows(role, permission)) {
            throw new AppException("PROJECT_FORBIDDEN", "Current user role is not allowed");
        }
    }

    public void requireAnyPermission(UUID projectId, ProjectPermission... permissions) {
        UUID userId = CurrentUserContext.requireUserId();
        Project project = projectMapper.findProjectById(projectId)
                .orElseThrow(() -> new AppException("PROJECT_NOT_FOUND", "Project not found"));
        if (!"ACTIVE".equals(project.getStatus())) {
            throw new AppException("PROJECT_NOT_FOUND", "Project not found");
        }
        ProjectRole role = roleFor(projectId, userId);
        for (ProjectPermission permission : permissions) {
            if (ProjectPermissionPolicy.allows(role, permission)) {
                return;
            }
        }
        throw new AppException("PROJECT_FORBIDDEN", "Current user role is not allowed");
    }

    public boolean hasPermission(UUID projectId, ProjectPermission permission) {
        try {
            requirePermission(projectId, permission);
            return true;
        } catch (AppException exception) {
            if ("PROJECT_FORBIDDEN".equals(exception.getErrorCode()) || "PROJECT_NOT_FOUND".equals(exception.getErrorCode())) {
                return false;
            }
            throw exception;
        }
    }

    public ProjectRole roleFor(UUID projectId, UUID userId) {
        ProjectMember member = projectMapper.findMember(projectId, userId)
                .orElseThrow(() -> new AppException("PROJECT_FORBIDDEN", "Current user cannot access this project"));
        return parseRole(member.getRole());
    }

    public ProjectRole parseRole(String roleText) {
        try {
            return ProjectRole.valueOf(roleText.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AppException("INVALID_PROJECT_ROLE", "Unsupported project role: " + roleText);
        }
    }
}
