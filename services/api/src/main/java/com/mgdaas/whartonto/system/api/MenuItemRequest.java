package com.mgdaas.whartonto.system.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record MenuItemRequest(
        @NotBlank @Size(max = 64) String itemKey,
        @NotBlank @Size(max = 128) String label,
        @NotBlank @Size(max = 255) String path,
        @Size(max = 64) String icon,
        @Size(max = 64) String iconKey,
        @NotBlank @Size(max = 64) String groupKey,
        @NotBlank @Size(max = 64) String groupLabel,
        @NotNull Integer groupSortOrder,
        boolean enabled,
        boolean fixed,
        @NotNull Integer sortOrder
) {
}
