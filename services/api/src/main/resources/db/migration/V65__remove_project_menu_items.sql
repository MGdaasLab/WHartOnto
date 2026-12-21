-- 项目级菜单被系统菜单取代:控制台侧边栏自 V58 起统一读取系统菜单目录
-- (system menu catalog via /api/v1/system/menu-items),项目级 menu_item 表及其
-- /api/v1/projects/{projectId}/menu-items 端点已无调用方,连同数据一并移除。

DROP TABLE IF EXISTS menu_item;
