package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateBranchRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9._/-]+$") String name,
        @Size(max = 2000) String description
) {
}
