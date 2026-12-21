package com.mgdaas.whartonto.system.api;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.system.model.MenuItem;
import com.mgdaas.whartonto.system.service.SystemMenuService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/system/menu-items")
public class SystemMenuController {
    private final SystemMenuService systemMenuService;

    public SystemMenuController(SystemMenuService systemMenuService) {
        this.systemMenuService = systemMenuService;
    }

    @GetMapping
    public ApiResponse<List<MenuItem>> listMenuItems() {
        return ApiResponse.ok(systemMenuService.listMenuItems());
    }

    @PutMapping
    public ApiResponse<List<MenuItem>> updateMenuItems(@Valid @RequestBody UpdateMenuItemsRequest request) {
        return ApiResponse.ok(systemMenuService.updateMenuItems(request));
    }
}
