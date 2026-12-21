package com.mgdaas.whartonto.project.api;

import jakarta.validation.constraints.NotBlank;

public record UpdateProjectMemberRoleRequest(@NotBlank String role) {
}