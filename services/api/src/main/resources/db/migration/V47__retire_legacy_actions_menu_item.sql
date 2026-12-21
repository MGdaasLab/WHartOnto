-- Retire the legacy 'actions' menu item and seed the system-level 'action-types'
-- entry that V46 only created per project. Disable instead of delete so menu
-- history stays auditable; the frontend also hides the legacy key defensively.

UPDATE menu_item
SET enabled = false, updated_at = now()
WHERE item_key = 'actions' AND enabled = true;

UPDATE system_menu_item
SET enabled = false, updated_at = now()
WHERE item_key = 'actions' AND enabled = true;

INSERT INTO system_menu_item (
    item_key, label, path, icon, icon_key, group_key, group_label,
    group_sort_order, enabled, fixed, sort_order
)
VALUES (
    'action-types',
    '动作管理',
    '/action-types',
    'send',
    'send',
    'modeling',
    '建模',
    30,
    true,
    false,
    40
)
ON CONFLICT (item_key) DO UPDATE
SET label = EXCLUDED.label,
    path = EXCLUDED.path,
    icon = EXCLUDED.icon,
    icon_key = EXCLUDED.icon_key,
    group_key = EXCLUDED.group_key,
    group_label = EXCLUDED.group_label,
    group_sort_order = EXCLUDED.group_sort_order,
    enabled = true,
    fixed = false,
    sort_order = EXCLUDED.sort_order,
    updated_at = now();

