ALTER TABLE menu_item ADD COLUMN IF NOT EXISTS icon_key VARCHAR(64);
ALTER TABLE menu_item ADD COLUMN IF NOT EXISTS group_key VARCHAR(64) NOT NULL DEFAULT 'overview';
ALTER TABLE menu_item ADD COLUMN IF NOT EXISTS group_label VARCHAR(64) NOT NULL DEFAULT '概览';
ALTER TABLE menu_item ADD COLUMN IF NOT EXISTS group_sort_order INTEGER NOT NULL DEFAULT 10;

UPDATE menu_item
SET
    label = CASE item_key
        WHEN 'pipelines' THEN '管道构建'
        WHEN 'mapping' THEN '多源映射'
        WHEN 'canvas' THEN '本体建模'
        WHEN 'menu-settings' THEN '菜单设置'
        ELSE label
    END,
    icon = CASE item_key
        WHEN 'members' THEN 'users'
        WHEN 'object-sets' THEN 'layers'
        WHEN 'actions' THEN 'send'
        WHEN 'ai-platform' THEN 'sparkles'
        ELSE icon
    END,
    icon_key = CASE item_key
        WHEN 'home' THEN 'home'
        WHEN 'pipelines' THEN 'pipeline'
        WHEN 'lineage' THEN 'lineage'
        WHEN 'data-sources' THEN 'database'
        WHEN 'mapping' THEN 'mapping'
        WHEN 'canvas' THEN 'canvas'
        WHEN 'object-sets' THEN 'layers'
        WHEN 'actions' THEN 'send'
        WHEN 'ai-platform' THEN 'sparkles'
        WHEN 'members' THEN 'users'
        WHEN 'menu-settings' THEN 'menu'
        ELSE COALESCE(icon_key, icon)
    END,
    group_key = CASE
        WHEN item_key = 'home' THEN 'overview'
        WHEN item_key IN ('pipelines', 'lineage', 'data-sources', 'mapping') THEN 'data'
        WHEN item_key IN ('canvas', 'object-sets', 'actions') THEN 'modeling'
        WHEN item_key = 'ai-platform' THEN 'intelligence'
        WHEN item_key IN ('members', 'menu-settings') THEN 'admin'
        ELSE group_key
    END,
    group_label = CASE
        WHEN item_key = 'home' THEN '概览'
        WHEN item_key IN ('pipelines', 'lineage', 'data-sources', 'mapping') THEN '数据'
        WHEN item_key IN ('canvas', 'object-sets', 'actions') THEN '建模'
        WHEN item_key = 'ai-platform' THEN '智能'
        WHEN item_key IN ('members', 'menu-settings') THEN '管理'
        ELSE group_label
    END,
    group_sort_order = CASE
        WHEN item_key = 'home' THEN 10
        WHEN item_key IN ('pipelines', 'lineage', 'data-sources', 'mapping') THEN 20
        WHEN item_key IN ('canvas', 'object-sets', 'actions') THEN 30
        WHEN item_key = 'ai-platform' THEN 40
        WHEN item_key IN ('members', 'menu-settings') THEN 50
        ELSE group_sort_order
    END,
    sort_order = CASE item_key
        WHEN 'home' THEN 10
        WHEN 'pipelines' THEN 10
        WHEN 'lineage' THEN 20
        WHEN 'data-sources' THEN 30
        WHEN 'mapping' THEN 40
        WHEN 'canvas' THEN 10
        WHEN 'object-sets' THEN 20
        WHEN 'actions' THEN 30
        WHEN 'ai-platform' THEN 10
        WHEN 'members' THEN 10
        WHEN 'menu-settings' THEN 20
        ELSE sort_order
    END
WHERE item_key IN (
    'home',
    'pipelines',
    'lineage',
    'data-sources',
    'mapping',
    'canvas',
    'object-sets',
    'actions',
    'ai-platform',
    'members',
    'menu-settings'
);
