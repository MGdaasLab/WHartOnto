package com.mgdaas.whartonto.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSystemUserRequest(
        @NotBlank @Size(max = 64) String username,
        @NotBlank @Size(max = 128) String displayName,
        @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 255) String password,
        @NotBlank String systemRole
) {
}
