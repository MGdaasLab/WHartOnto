-- Seed the AI workbench menu item as a system menu entry (智能 group, before AI provider config)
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
    'ai-workbench',
    '智能工作台',
    '/ai/workbench',
    'bot',
    'bot',
    'intelligence',
    '智能',
    40,
    true,
    false,
    5
);
