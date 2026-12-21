CREATE TABLE system_menu_item (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    item_key VARCHAR(64) NOT NULL UNIQUE,
    label VARCHAR(128) NOT NULL,
    path VARCHAR(255) NOT NULL,
    icon VARCHAR(64),
    icon_key VARCHAR(64),
    group_key VARCHAR(64) NOT NULL,
    group_label VARCHAR(64) NOT NULL,
    group_sort_order INTEGER NOT NULL DEFAULT 10,
    enabled BOOLEAN NOT NULL DEFAULT true,
    fixed BOOLEAN NOT NULL DEFAULT false,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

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
VALUES
    ('home', '工作台', '/home', 'home', 'home', 'overview', '概览', 10, true, true, 10),
    ('data-sources', '数据源', '/data-sources', 'database', 'database', 'data', '数据', 20, true, false, 10),
    ('mapping', '数据映射', '/mapping', 'mapping', 'mapping', 'data', '数据', 20, true, false, 20),
    ('pipelines', '管道运行', '/pipelines', 'pipeline', 'pipeline', 'data', '数据', 20, true, false, 30),
    ('lineage', '数据血缘', '/lineage', 'lineage', 'lineage', 'data', '数据', 20, true, false, 40),
    ('canvas', '本体建模', '/ontology/canvas', 'canvas', 'canvas', 'modeling', '建模', 30, true, true, 10),
    ('ai-platform', 'AI 模型配置', '/ai/model-config', 'bot', 'bot', 'intelligence', '智能', 40, true, false, 10),
    ('members', '成员管理', '/members', 'users', 'users', 'admin', '管理', 50, true, true, 10),
    ('audit-events', '审计日志', '/audit-events', 'shield', 'shield', 'admin', '管理', 50, true, true, 30);
