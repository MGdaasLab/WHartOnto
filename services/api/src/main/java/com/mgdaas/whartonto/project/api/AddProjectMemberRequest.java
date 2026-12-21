package com.mgdaas.whartonto.project.api;

import jakarta.validation.constraints.NotBlank;

public record AddProjectMemberRequest(
        @NotBlank String username,
        @NotBlank String role
) {
}
