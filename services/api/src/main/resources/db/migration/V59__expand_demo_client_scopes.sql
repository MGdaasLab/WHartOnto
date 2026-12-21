-- WHONTO-103 scope 目录扩展:种子演示客户端开通全部 scope。
-- V57 入库时目录只有 6 个 scope;目录随后扩展为 12 个(mcp/profile + 6 域 read/write
-- + ai:read + action:execute),种子客户端按新目录开通全部 scope,
-- consent 页由用户勾选决定实际授予的子集。
-- 遵循迁移不可变原则:V57 保持入库原样,本迁移仅 UPDATE 种子数据。
UPDATE oauth_client
SET scopes = 'mcp profile project:read project:write ontology:read ontology:write object:read object:write integration:read integration:write ai:read action:execute',
    updated_at = now()
WHERE client_id = 'whartonto-mcp-demo';
