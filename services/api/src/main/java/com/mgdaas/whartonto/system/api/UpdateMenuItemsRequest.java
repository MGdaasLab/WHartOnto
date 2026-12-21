package com.mgdaas.whartonto.system.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record UpdateMenuItemsRequest(@NotEmpty List<@Valid MenuItemRequest> items) {
}
