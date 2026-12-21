package com.mgdaas.whartonto.identity.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetSystemUserPasswordRequest(
        @NotBlank @Size(max = 255) String newPassword
) {
}
