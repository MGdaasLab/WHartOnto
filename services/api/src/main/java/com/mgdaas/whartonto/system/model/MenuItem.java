package com.mgdaas.whartonto.system.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class MenuItem {
    private UUID id;
    private UUID projectId;
    private String itemKey;
    private String label;
    private String path;
    private String icon;
    private String iconKey;
    private String groupKey;
    private String groupLabel;
    private int groupSortOrder;
    private boolean enabled;
    private boolean fixed;
    private int sortOrder;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public MenuItem() {
    }

    public MenuItem(UUID id, UUID projectId, String itemKey, String label, String path, String icon, String iconKey, String groupKey, String groupLabel, int groupSortOrder, boolean enabled, boolean fixed, int sortOrder, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.itemKey = itemKey;
        this.label = label;
        this.path = path;
        this.icon = icon;
        this.iconKey = iconKey;
        this.groupKey = groupKey;
        this.groupLabel = groupLabel;
        this.groupSortOrder = groupSortOrder;
        this.enabled = enabled;
        this.fixed = fixed;
        this.sortOrder = sortOrder;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getItemKey() { return itemKey; }
    public void setItemKey(String itemKey) { this.itemKey = itemKey; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }
    public String getIconKey() { return iconKey; }
    public void setIconKey(String iconKey) { this.iconKey = iconKey; }
    public String getGroupKey() { return groupKey; }
    public void setGroupKey(String groupKey) { this.groupKey = groupKey; }
    public String getGroupLabel() { return groupLabel; }
    public void setGroupLabel(String groupLabel) { this.groupLabel = groupLabel; }
    public int getGroupSortOrder() { return groupSortOrder; }
    public void setGroupSortOrder(int groupSortOrder) { this.groupSortOrder = groupSortOrder; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isFixed() { return fixed; }
    public void setFixed(boolean fixed) { this.fixed = fixed; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
