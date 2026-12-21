package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProposalRequest(
        @NotBlank @Size(max = 255) String title,
        @Size(max = 2000) String description,
        String diffJson
) {
}