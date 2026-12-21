package com.mgdaas.whartonto.project.api;

import com.mgdaas.whartonto.audit.model.AuditEvent;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.project.model.Project;
import com.mgdaas.whartonto.project.model.ProjectMember;
import com.mgdaas.whartonto.project.service.ProjectService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ProjectController {
    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @GetMapping("/projects")
    public ApiResponse<List<ProjectAccessSummary>> listProjects() {
        return ApiResponse.ok(projectService.listProjects());
    }

    @PostMapping("/projects")
    public ApiResponse<Project> createProject(@Valid @RequestBody CreateProjectRequest request) {
        return ApiResponse.ok(projectService.createProject(request));
    }

    @PatchMapping("/projects/{projectId}")
    public ApiResponse<Project> updateProject(
            @PathVariable UUID projectId,
            @Valid @RequestBody UpdateProjectRequest request
    ) {
        return ApiResponse.ok(projectService.updateProject(projectId, request));
    }

    @DeleteMapping("/projects/{projectId}")
    public ApiResponse<Void> deleteProject(@PathVariable UUID projectId) {
        projectService.deleteProject(projectId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/projects/{projectId}")
    public ApiResponse<Project> getProject(@PathVariable UUID projectId) {
        return ApiResponse.ok(projectService.getProject(projectId));
    }

    @GetMapping("/projects/{projectId}/members")
    public ApiResponse<List<ProjectMember>> listMembers(@PathVariable UUID projectId) {
        return ApiResponse.ok(projectService.listMembers(projectId));
    }

    @PostMapping("/projects/{projectId}/members")
    public ApiResponse<List<ProjectMember>> addMember(
            @PathVariable UUID projectId,
            @Valid @RequestBody AddProjectMemberRequest request
    ) {
        return ApiResponse.ok(projectService.addMember(projectId, request));
    }

    @PatchMapping("/projects/{projectId}/members/{memberId}")
    public ApiResponse<List<ProjectMember>> updateMemberRole(
            @PathVariable UUID projectId,
            @PathVariable UUID memberId,
            @Valid @RequestBody UpdateProjectMemberRoleRequest request
    ) {
        return ApiResponse.ok(projectService.updateMemberRole(projectId, memberId, request.role()));
    }

    @DeleteMapping("/projects/{projectId}/members/{memberId}")
    public ApiResponse<Void> removeMember(@PathVariable UUID projectId, @PathVariable UUID memberId) {
        projectService.removeMember(projectId, memberId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/projects/{projectId}/audit-events")
    public ApiResponse<List<AuditEvent>> listAuditEvents(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        return ApiResponse.ok(projectService.listAuditEvents(projectId, limit));
    }

    @PostMapping("/projects/{projectId}/switch")
    public ApiResponse<Void> switchProject(@PathVariable UUID projectId) {
        projectService.recordProjectSwitch(projectId);
        return ApiResponse.ok(null);
    }
}
