package com.mgdaas.whartonto.project.security;

import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;

import java.util.EnumSet;
import java.util.Set;

public final class ProjectPermissionPolicy {
    private static final Set<ProjectPermission> PROJECT_ADMIN_PERMISSIONS = EnumSet.allOf(ProjectPermission.class);
    private static final Set<ProjectPermission> ONTOLOGY_EDITOR_PERMISSIONS = EnumSet.of(
            ProjectPermission.PROJECT_READ,
            ProjectPermission.MEMBER_READ,
            ProjectPermission.ONTOLOGY_READ,
            ProjectPermission.ONTOLOGY_EDIT,
            ProjectPermission.ONTOLOGY_BRANCH_WRITE,
            ProjectPermission.ONTOLOGY_PROPOSAL_SUBMIT,
            ProjectPermission.INTEGRATION_READ,
            ProjectPermission.MAPPING_EDIT,
            ProjectPermission.HYDRATION_RUN,
            ProjectPermission.AI_CONFIG_READ,
            ProjectPermission.ACTION_DEFINE,
            ProjectPermission.ACTION_EXECUTE
    );
    private static final Set<ProjectPermission> ANALYST_PERMISSIONS = EnumSet.of(
            ProjectPermission.PROJECT_READ,
            ProjectPermission.MEMBER_READ,
            ProjectPermission.ONTOLOGY_READ,
            ProjectPermission.OBJECT_EXPLORE,
            ProjectPermission.ANALYTICS_READ,
            ProjectPermission.INTEGRATION_READ,
            ProjectPermission.AI_CONFIG_READ,
            ProjectPermission.ACTION_EXECUTE
    );
    private static final Set<ProjectPermission> VIEWER_PERMISSIONS = EnumSet.of(
            ProjectPermission.PROJECT_READ,
            ProjectPermission.MEMBER_READ,
            ProjectPermission.ONTOLOGY_READ,
            ProjectPermission.INTEGRATION_READ,
            ProjectPermission.AI_CONFIG_READ
    );

    private ProjectPermissionPolicy() {
    }

    public static Set<ProjectPermission> permissionsFor(ProjectRole role) {
        return switch (role) {
            case PROJECT_ADMIN -> PROJECT_ADMIN_PERMISSIONS;
            case ONTOLOGY_EDITOR -> ONTOLOGY_EDITOR_PERMISSIONS;
            case ANALYST -> ANALYST_PERMISSIONS;
            case VIEWER -> VIEWER_PERMISSIONS;
        };
    }

    public static boolean allows(ProjectRole role, ProjectPermission permission) {
        return permissionsFor(role).contains(permission);
    }
}
