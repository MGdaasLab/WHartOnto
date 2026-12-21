package com.mgdaas.whartonto.identity.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @NotBlank @Size(max = 128) String displayName,
        @Email @Size(max = 255) String email,
        @Size(max = 1_500_000) String avatarUrl
) {
}
