INSERT INTO system_menu_item (
    item_key,
    label,
    path,
    icon,
    icon_key,
    group_key,
    group_label,
    group_sort_order,
    enabled,
    fixed,
    sort_order
)
VALUES (
    'project-settings',
    '项目设置',
    '/project-settings',
    'settings',
    'settings',
    'admin',
    '管理',
    50,
    true,
    true,
    20
)
ON CONFLICT (item_key) DO UPDATE
SET label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = EXCLUDED.enabled,
    fixed = EXCLUDED.fixed,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();
