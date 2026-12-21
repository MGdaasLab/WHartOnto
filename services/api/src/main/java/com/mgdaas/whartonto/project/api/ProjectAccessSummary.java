package com.mgdaas.whartonto.project.api;

import com.mgdaas.whartonto.project.model.Project;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;

import java.util.List;
import java.util.UUID;

public record ProjectAccessSummary(
        UUID id,
        String code,
        String name,
        String description,
        String status,
        ProjectRole role,
        List<ProjectPermission> permissions
) {
    public static ProjectAccessSummary from(Project project, ProjectRole role, List<ProjectPermission> permissions) {
        return new ProjectAccessSummary(
                project.getId(),
                project.getCode(),
                project.getName(),
                project.getDescription(),
                project.getStatus(),
                role,
                permissions
        );
    }
}
