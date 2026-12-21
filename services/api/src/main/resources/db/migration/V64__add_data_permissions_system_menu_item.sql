-- WHONTO-38: the console sidebar reads the system menu catalog
-- (system_menu_item via /api/v1/system/menu-items), while V63 only seeded
-- the project-level menu_item table. Seed the system catalog entry so the
-- 数据权限 page appears in the sidebar, following the V41/V51 pattern.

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
    'data-permissions',
    '数据权限',
    '/data-permissions',
    'shield',
    'shield',
    'admin',
    '管理',
    50,
    true,
    false,
    55
)
ON CONFLICT (item_key) DO NOTHING;
