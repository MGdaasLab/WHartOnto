package com.mgdaas.whartonto.system.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.model.SystemPermission;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.identity.security.SystemAuthorizationService;
import com.mgdaas.whartonto.system.api.MenuItemRequest;
import com.mgdaas.whartonto.system.api.UpdateMenuItemsRequest;
import com.mgdaas.whartonto.system.mapper.SystemMenuMapper;
import com.mgdaas.whartonto.system.model.MenuItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class SystemMenuService {
    private final SystemMenuMapper systemMenuMapper;
    private final SystemAuthorizationService systemAuthorizationService;
    private final AuditEventService auditEventService;

    public SystemMenuService(
            SystemMenuMapper systemMenuMapper,
            SystemAuthorizationService systemAuthorizationService,
            AuditEventService auditEventService
    ) {
        this.systemMenuMapper = systemMenuMapper;
        this.systemAuthorizationService = systemAuthorizationService;
        this.auditEventService = auditEventService;
    }

    public List<MenuItem> listMenuItems() {
        CurrentUserContext.requireUserId();
        return systemMenuMapper.findMenuItems();
    }

    @Transactional
    public List<MenuItem> updateMenuItems(UpdateMenuItemsRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        systemAuthorizationService.requirePermission(SystemPermission.SYSTEM_MENU_MANAGE);
        validate(request.items());

        systemMenuMapper.deleteMenuItems();
        LocalDateTime now = LocalDateTime.now();
        for (MenuItemRequest item : request.items()) {
            systemMenuMapper.insertMenuItem(new MenuItem(
                    UUID.randomUUID(),
                    null,
                    item.itemKey().trim(),
                    item.label().trim(),
                    normalizePath(item.path()),
                    item.icon(),
                    item.iconKey() != null ? item.iconKey() : item.icon(),
                    item.groupKey().trim(),
                    item.groupLabel().trim(),
                    item.groupSortOrder(),
                    item.enabled(),
                    item.fixed(),
                    item.sortOrder(),
                    now,
                    now
            ));
        }
        auditEventService.record(null, actorId, "SYSTEM_MENU_UPDATED", "system_menu_item", "system", "{\"count\":" + request.items().size() + "}");
        return systemMenuMapper.findMenuItems();
    }

    private void validate(List<MenuItemRequest> items) {
        Set<String> itemKeys = new HashSet<>();
        for (MenuItemRequest item : items) {
            String key = item.itemKey().trim();
            if (!itemKeys.add(key)) {
                throw new AppException("SYSTEM_MENU_DUPLICATE_ITEM", "Duplicate system menu item: " + key);
            }
            if (item.fixed() && !item.enabled()) {
                throw new AppException("SYSTEM_MENU_FIXED_DISABLED", "Fixed system menu item cannot be disabled: " + key);
            }
        }
    }

    private String normalizePath(String path) {
        String trimmed = path.trim();
        if (trimmed.startsWith("/") || trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed;
        }
        return "/" + trimmed;
    }
}
