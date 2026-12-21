package com.mgdaas.whartonto.integration.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateDataSourceRequest(
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 64) @Pattern(
                regexp = "^[a-z][a-z0-9_-]*$",
                message = "数据源编码只能以小写字母开头，且只能包含小写字母、数字、下划线或中划线"
        ) String code,
        @NotBlank @Size(max = 64) String type,
        String configJson
) {
}
