package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.project.api.ProjectAccessSummary;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.model.SystemRole;

import java.util.List;

public record MeResponse(
        UserSummary user,
        SystemRole systemRole,
        List<SystemPermission> systemPermissions,
        List<ProjectAccessSummary> projects
) {
}
