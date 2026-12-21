INSERT INTO menu_item (
    project_id,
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
SELECT
    p.id,
    'audit-events',
    '审计日志',
    '/audit-events',
    'shield',
    'shield',
    'admin',
    '管理',
    50,
    true,
    true,
    30
FROM project p
ON CONFLICT (project_id, item_key) DO UPDATE
SET
    label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = true,
    fixed = true,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();
