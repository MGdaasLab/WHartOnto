-- OAuth 客户端是平台级资源：oauth_client 无 project_id、scope 不含项目维度、
-- MCP 工具按 projectId 逐次校验而客户端本身跨项目。
-- 其控制台入口改由「系统管理」组按 SYSTEM_OAUTH_CLIENT_READ 权限渲染，
-- 不再作为可配置的系统菜单条目。V57 曾把它插入 system_menu_item 的「管理」组，此处退役。
DELETE FROM system_menu_item WHERE item_key = 'oauth-clients';
