package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.NotBlank;

public record CanvasLayoutRequest(@NotBlank String layoutJson) {
}