/**
 * MCP scope 目录(与后端 OAuthScopeCatalog 单一事实来源对齐,手动镜像)。
 * PAT 创建与 OAuth 应用管理共用;新增 scope 时两侧同步维护。
 */
export const MCP_SCOPES = [
  'mcp',
  'profile',
  'project:read',
  'project:write',
  'ontology:read',
  'ontology:write',
  'object:read',
  'object:write',
  'integration:read',
  'integration:write',
  'ai:read',
  'action:execute'
] as const;

export const MCP_SCOPE_LABELS: Record<string, string> = {
  mcp: 'MCP 工具访问',
  profile: '基础资料',
  'project:read': '项目读取',
  'project:write': '项目管理',
  'ontology:read': '本体模型读取',
  'ontology:write': '本体模型修改',
  'object:read': '对象数据读取',
  'object:write': '对象数据写入',
  'integration:read': '数据集成读取',
  'integration:write': '数据集成操作',
  'ai:read': 'AI 配置读取',
  'action:execute': '动作执行'
};

export function scopeLabel(scope: string): string {
  return MCP_SCOPE_LABELS[scope] ?? scope;
}
