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
    'object-sets',
    '对象集合',
    '/object-sets',
    'layers',
    'layers',
    'modeling',
    '建模',
    30,
    true,
    false,
    20
)
ON CONFLICT (item_key) DO NOTHING;
