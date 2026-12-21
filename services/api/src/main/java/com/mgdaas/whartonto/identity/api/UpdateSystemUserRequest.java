package com.mgdaas.whartonto.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateSystemUserRequest(
        @NotBlank @Size(max = 128) String displayName,
        @Email @Size(max = 255) String email,
        @NotBlank String status,
        @NotBlank String systemRole
) {
}
