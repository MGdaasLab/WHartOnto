package com.mgdaas.whartonto.project.service;

import com.mgdaas.whartonto.audit.model.AuditEvent;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.outbox.AuthzOutboxService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.api.AddProjectMemberRequest;
import com.mgdaas.whartonto.project.api.CreateProjectRequest;
import com.mgdaas.whartonto.project.api.ProjectAccessSummary;
import com.mgdaas.whartonto.project.api.UpdateProjectRequest;
import com.mgdaas.whartonto.project.mapper.ProjectMapper;
import com.mgdaas.whartonto.project.model.Project;
import com.mgdaas.whartonto.project.model.ProjectMember;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProjectService {
    private final ProjectMapper projectMapper;
    private final UserAccountMapper userAccountMapper;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final AuditEventService auditEventService;
    private final AuthzOutboxService authzOutboxService;

    public ProjectService(
            ProjectMapper projectMapper,
            UserAccountMapper userAccountMapper,
            ProjectAuthorizationService projectAuthorizationService,
            AuditEventService auditEventService,
            AuthzOutboxService authzOutboxService
    ) {
        this.projectMapper = projectMapper;
        this.userAccountMapper = userAccountMapper;
        this.projectAuthorizationService = projectAuthorizationService;
        this.auditEventService = auditEventService;
        this.authzOutboxService = authzOutboxService;
    }

    public List<ProjectAccessSummary> listProjects() {
        return projectAuthorizationService.listAccessSummaries(CurrentUserContext.requireUserId());
    }

    public Project getProject(UUID projectId) {
        requirePermission(projectId, ProjectPermission.PROJECT_READ);
        return projectMapper.findProjectById(projectId)
                .orElseThrow(() -> new AppException("PROJECT_NOT_FOUND", "Project not found"));
    }

    @Transactional
    public Project createProject(CreateProjectRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectMapper.findProjectByCode(request.code()).ifPresent(existing -> {
            throw new AppException("PROJECT_CODE_EXISTS", "Project code already exists");
        });

        LocalDateTime now = LocalDateTime.now();
        Project project = new Project(
                UUID.randomUUID(),
                request.code(),
                request.name(),
                request.description(),
                "ACTIVE",
                actorId,
                now,
                now
        );
        projectMapper.insertProject(project);
        projectMapper.insertMember(UUID.randomUUID(), project.getId(), actorId, ProjectRole.PROJECT_ADMIN.name());
        auditEventService.record(project.getId(), actorId, "PROJECT_CREATED", "project", project.getId().toString(), "{\"code\":\"" + project.getCode() + "\"}");
        return project;
    }

    @Transactional
    public Project updateProject(UUID projectId, UpdateProjectRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        String code = request.code().trim();
        projectMapper.findProjectByCodeExcludingId(code, projectId).ifPresent(existing -> {
            throw new AppException("PROJECT_CODE_EXISTS", "Project code already exists");
        });

        int updated = projectMapper.updateProject(
                projectId,
                code,
                request.name().trim(),
                request.description() == null || request.description().trim().isEmpty() ? null : request.description().trim()
        );
        if (updated == 0) {
            throw new AppException("PROJECT_NOT_FOUND", "Project not found");
        }
        Project project = projectMapper.findProjectById(projectId)
                .orElseThrow(() -> new AppException("PROJECT_NOT_FOUND", "Project not found"));
        auditEventService.record(projectId, actorId, "PROJECT_UPDATED", "project", projectId.toString(), "{\"code\":\"" + project.getCode() + "\"}");
        return project;
    }

    @Transactional
    public void deleteProject(UUID projectId) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        int deleted = projectMapper.softDeleteProject(projectId);
        if (deleted == 0) {
            throw new AppException("PROJECT_NOT_FOUND", "Project not found");
        }
        auditEventService.record(projectId, actorId, "PROJECT_DELETED", "project", projectId.toString(), "{}");
    }

    public List<ProjectMember> listMembers(UUID projectId) {
        requirePermission(projectId, ProjectPermission.MEMBER_READ);
        return projectMapper.findMembersByProjectId(projectId);
    }

    @Transactional
    public List<ProjectMember> addMember(UUID projectId, AddProjectMemberRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        ProjectRole role = projectAuthorizationService.parseRole(request.role());
        UserAccount user = userAccountMapper.findActiveByUsername(request.username().trim())
                .orElseThrow(() -> new AppException("SYSTEM_USER_NOT_FOUND", "System user not found"));
        projectMapper.insertMember(UUID.randomUUID(), projectId, user.getId(), role.name());
        authzOutboxService.append(AuthzOutboxService.PROJECT_AUTHORIZATION, projectId, "PROJECT_MEMBER_ADDED",
                Map.of("userId", user.getId(), "role", role.name()));
        auditEventService.record(projectId, actorId, "PROJECT_MEMBER_ADDED", "project_member", user.getId().toString(), "{\"role\":\"" + role.name() + "\",\"username\":\"" + user.getUsername() + "\"}");
        return projectMapper.findMembersByProjectId(projectId);
    }

    @Transactional
    public List<ProjectMember> updateMemberRole(UUID projectId, UUID memberId, String roleText) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        ProjectRole role = projectAuthorizationService.parseRole(roleText);
        ProjectMember member = projectMapper.findMemberById(projectId, memberId)
                .orElseThrow(() -> new AppException("PROJECT_MEMBER_NOT_FOUND", "Project member not found"));
        ensureCanChangeRole(projectId, member, role);
        int updated = projectMapper.updateMemberRole(projectId, memberId, role.name());
        if (updated == 0) {
            throw new AppException("PROJECT_MEMBER_NOT_FOUND", "Project member not found");
        }
        authzOutboxService.append(AuthzOutboxService.PROJECT_AUTHORIZATION, projectId, "PROJECT_MEMBER_ROLE_UPDATED",
                Map.of("memberId", memberId, "userId", member.getUserId(), "role", role.name()));
        auditEventService.record(projectId, actorId, "PROJECT_MEMBER_ROLE_UPDATED", "project_member", memberId.toString(), "{\"role\":\"" + role.name() + "\"}");
        return projectMapper.findMembersByProjectId(projectId);
    }

    @Transactional
    public void removeMember(UUID projectId, UUID memberId) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        ProjectMember member = projectMapper.findMemberById(projectId, memberId)
                .orElseThrow(() -> new AppException("PROJECT_MEMBER_NOT_FOUND", "Project member not found"));
        ensureCanRemoveMember(projectId, member);
        int deleted = projectMapper.deleteMember(projectId, memberId);
        if (deleted == 0) {
            throw new AppException("PROJECT_MEMBER_NOT_FOUND", "Project member not found");
        }
        authzOutboxService.append(AuthzOutboxService.PROJECT_AUTHORIZATION, projectId, "PROJECT_MEMBER_REMOVED",
                Map.of("memberId", memberId, "userId", member.getUserId()));
        auditEventService.record(projectId, actorId, "PROJECT_MEMBER_REMOVED", "project_member", memberId.toString(), "{}");
    }

    public List<AuditEvent> listAuditEvents(UUID projectId, int limit) {
        requirePermission(projectId, ProjectPermission.AUDIT_READ);
        return auditEventService.listProjectEvents(projectId, limit);
    }

    @Transactional
    public void recordProjectSwitch(UUID projectId) {
        UUID actorId = CurrentUserContext.requireUserId();
        requirePermission(projectId, ProjectPermission.PROJECT_READ);
        auditEventService.record(projectId, actorId, "PROJECT_SWITCHED", "project", projectId.toString(), "{}");
    }

    public void requireProjectAccess(UUID projectId) {
        requirePermission(projectId, ProjectPermission.PROJECT_READ);
    }

    public void requireRole(UUID projectId, ProjectRole requiredRole) {
        ProjectPermission permission = switch (requiredRole) {
            case PROJECT_ADMIN -> ProjectPermission.MEMBER_MANAGE;
            case ONTOLOGY_EDITOR -> ProjectPermission.ONTOLOGY_EDIT;
            default -> ProjectPermission.PROJECT_READ;
        };
        requirePermission(projectId, permission);
    }

    public void requirePermission(UUID projectId, ProjectPermission permission) {
        projectAuthorizationService.requirePermission(projectId, permission);
    }

    private void ensureCanChangeRole(UUID projectId, ProjectMember member, ProjectRole nextRole) {
        ProjectRole currentRole = projectAuthorizationService.parseRole(member.getRole());
        if (currentRole == ProjectRole.PROJECT_ADMIN && nextRole != ProjectRole.PROJECT_ADMIN && isLastProjectAdmin(projectId)) {
            throw new AppException("PROJECT_LAST_ADMIN", "Project must keep at least one admin");
        }
    }

    private void ensureCanRemoveMember(UUID projectId, ProjectMember member) {
        ProjectRole currentRole = projectAuthorizationService.parseRole(member.getRole());
        if (currentRole == ProjectRole.PROJECT_ADMIN && isLastProjectAdmin(projectId)) {
            throw new AppException("PROJECT_LAST_ADMIN", "Project must keep at least one admin");
        }
    }

    private boolean isLastProjectAdmin(UUID projectId) {
        return projectMapper.countMembersByRole(projectId, ProjectRole.PROJECT_ADMIN.name()) <= 1;
    }
}
