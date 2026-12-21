-- PAT scope 限制:授权 scope 集合,空格分隔(与 oauth_client.scopes 存储约定一致)。
-- 语义:NULL = 存量令牌,视为受限零授权(所有 MCP 工具拒绝);新建令牌必须至少含 mcp。
-- 值必须 ⊆ OAuthScopeCatalog(12 个内置 scope),由 ApiTokenService 创建时校验。
ALTER TABLE api_token ADD COLUMN scopes TEXT;
