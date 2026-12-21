# WHartOnto MCP Server

WHartOnto 平台能力通过 [Model Context Protocol](https://modelcontextprotocol.io) (MCP) 开放给外部 Agent（Claude Code、Cursor 等），同进程部署在 API 服务上。

## 端点与传输

- 端点：`POST /mcp`（Streamable HTTP，官方 Java SDK `HttpServletStreamableServerTransportProvider`）
- 协议版本协商：`2025-06-18`
- 会话：初始化握手后返回 `mcp-session-id` 头，后续请求携带

## 认证（双轨）

### 轨道一：PAT Bearer（脚本 / CI 场景）

外部客户端使用**个人访问令牌（PAT）**：

```bash
# 1. 用控制台账号登录后创建令牌（明文仅返回一次）
curl -X POST http://localhost:8080/api/v1/me/tokens \
  -H 'Content-Type: application/json' \
  -b 'WHARTONTO_SESSION=...' \
  -d '{"name": "claude-code"}'
# => {"data": {"token": "whonto_xxxxxxxx..."}}

# 2. MCP 调用
curl -X POST http://localhost:8080/mcp \
  -H 'Authorization: Bearer whonto_xxxxxxxx...' \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{...}}'
```

- 令牌形如 `whonto_<43位>`，库中仅存 SHA-256 摘要
- 吊销：`DELETE /api/v1/me/tokens/{id}`

### 轨道二：内置 OAuth 2.1 授权服务器（交互式 MCP 客户端，WHONTO-103）

平台自带 OAuth 2.1 授权服务器（Spring Authorization Server），随 API 进程启用，无需外部身份提供方：

```
客户端裸调 /mcp → 401 + WWW-Authenticate: Bearer resource_metadata="…/.well-known/oauth-protected-resource"
  → 客户端拉取 RFC 9728 / RFC 8414 元数据 → 授权码 + PKCE（/oauth2/authorize）
  → 控制台登录（LOCAL / LDAP）+ 同意授权（/oauth/consent）→ 换取 JWT access token（/oauth2/token）
  → Bearer 调 /mcp → 内置 RSA 公钥验签 + security_version 实时校验
```

- 401 时的 `WWW-Authenticate` 头始终返回（`mcp-remote` 等客户端据此自动触发 OAuth 发现与浏览器授权）
- 双轨并存：`whonto_` 前缀走 PAT 表，其余 Bearer token 按内置 OAuth 2.1 JWT 验签
- 完整发现、PKCE 流程、客户端凭证与吊销机制详见 [`docs/mcp-oauth.md`](mcp-oauth.md)

**权限模型**：无论 PAT 还是 OAuth JWT，均代表对应用户（且受 OAuth scope 收窄），继承其系统角色、项目角色与数据权限策略。工具内部经 `ProjectService.requirePermission` 完成项目级校验（如 `ONTOLOGY_READ`、`OBJECT_EXPLORE`、`INTEGRATION_READ`、`AI_CONFIG_READ`），无新增授权面。

## 工具清单（v2 完整版，48 个 = 导航 3 + 项目运营 6 + 本体读取 5 + 建模写 10 + 数据运行 6 + 数据集成 9 + 动作 9）

### 导航组（会话起点）
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `identity.whoami` | 当前凭证身份自省：用户摘要+系统角色/权限+认证策略+OAuth scope 上下文（**先调这个确认身份**） | 登录即可（OAuth token 需 `profile` scope） |
| `project.list` | 当前用户可访问的项目+角色+权限摘要（**先调这个定位 projectId**） | 登录即可 |
| `project.get` | 项目详情+成员列表 | PROJECT_READ |

### 项目运营组（迭代2）
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `project.create` | 创建项目（创建者成为 PROJECT_ADMIN） | 登录即可 |
| `project.update` | 更新项目信息 | MEMBER_MANAGE |
| `project.add_member` ⚠️ | 添加成员并赋角色 | MEMBER_MANAGE |
| `project.update_member_role` ⚠️ | 变更成员角色 | MEMBER_MANAGE |
| `project.remove_member` ⚠️ | 移除成员 | MEMBER_MANAGE |
| `project.list_audit_events` | 项目审计事件（含 MCP 调用记录） | AUDIT_READ |

### 本体读取组
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `ontology.list_object_types` | 对象类型列表（includeProperties=true 嵌入属性） | ONTOLOGY_READ |
| `ontology.get_object_type` | 单类型详情+全部属性定义 | ONTOLOGY_READ |
| `ontology.list_link_types` | 链接类型（对象间关系） | ONTOLOGY_READ |
| `ontology.list_branches` | 分支列表 | ONTOLOGY_READ |
| `ontology.list_commits` | 分支提交列表 | ONTOLOGY_READ |

### 建模写组（迭代2；WHONTO-101 起强制分支化）
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `ontology.create_object_type` | 在 **OPEN 分支**上创建对象类型，可选内联全部属性（推荐：对象+属性+主键一次调用产出**单个** diff commit）：生成结构化 diff commit，不直接写 main | ONTOLOGY_BRANCH_WRITE |
| `ontology.update_object_type` | 在 **OPEN 分支**上修改对象类型：生成 `object.update` diff commit；`primaryKeyProperty` 必须指向该对象 required=true 的属性 | ONTOLOGY_BRANCH_WRITE |
| `ontology.create_property` | 在 **OPEN 分支**上添加属性（类型枚举进 schema）：生成 `property.create` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.create_link_type` | 在 **OPEN 分支**上创建链接类型（cardinality 枚举）：生成 `link.create` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.update_property` | 在 **OPEN 分支**上部分更新属性（只传要改的字段，enumValues 捷径组装 ruleJson）：生成 `property.update` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.delete_property` | 在 **OPEN 分支**上删除属性：生成 `property.delete` diff commit（发布时才物理删除；同分支重建同 code 合法） | ONTOLOGY_BRANCH_WRITE |
| `ontology.update_link_type` | 在 **OPEN 分支**上部分更新链接类型：生成 `link.update` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.delete_link_type` | 在 **OPEN 分支**上删除链接类型：生成 `link.delete` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.delete_object_type` | 在 **OPEN 分支**上删除对象类型（分支可见状态下须无属性无链接）：生成 `object.delete` diff commit | ONTOLOGY_BRANCH_WRITE |
| `ontology.create_branch` | 创建 OPEN 分支（基于最新版本），建模写工具的前置 | ONTOLOGY_BRANCH_WRITE |

> **分支工作流约束（WHONTO-101）**：9 个建模写工具均要求必填 `branchId`（分支必须 OPEN，否则报 `ONTOLOGY_BRANCH_NOT_OPEN`）；无 `branchId` 报 `MCP_ARGUMENT_REQUIRED` 并引导先调 `ontology.create_branch`。每次建模写操作在分支上产生一个 commit（diff 结构与控制台/AI 建模一致），由人工在控制台走 merge proposal → 审批 → 发布，发布时才应用到 main。审批链（proposal/approve/publish）刻意不开放——留人工在控制台执行。

### 数据运行组（schema 全结构化）
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `run.search_objects` | 对象搜索：filters=[{property, operator, value}] AND 组合 | OBJECT_EXPLORE |
| `run.get_object` | 单对象下钻 | OBJECT_EXPLORE |
| `run.traverse_objects` | 多跳链接遍历（1-3 跳，影响面追溯，如"该供应商影响哪些订单"） | OBJECT_EXPLORE |
| `run.aggregate_objects` | 聚合：metrics + groupBy/timeWindow | OBJECT_EXPLORE |
| `run.create_object_set` | 搜索固化为对象集（DYNAMIC/STATIC） | OBJECT_EXPLORE |
| `run.resolve_object_set` | 对象集分页解析（动作执行前预览） | OBJECT_EXPLORE |

> **聚合容量（2026-10-21）**：`run.aggregate_objects` 在 PostgreSQL 上走 SQL 下推（过滤/分桶在库内完成），
> 不再受 10k 候选集上限约束；当数据库不是 PostgreSQL、或 `whartonto.analysis.aggregation.pushdown-enabled=false`
> 时回落内存参考实现，此时单个对象类型存活对象 > 10,000 会返回 `OBJECT_QUERY_TOO_BROAD`（HTTP 400）。

### 数据集成组
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `intg.list_datasources` | 数据源列表（不含凭据） | INTEGRATION_READ |
| `intg.test_connection` | 测试临时连接配置（不保存） | INTEGRATION_MANAGE |
| `intg.discover_schema` | 探测已注册数据源的表结构 | INTEGRATION_MANAGE |
| `intg.list_datasets` | 数据集列表 | INTEGRATION_READ |
| `intg.list_fields` | 读取数据集字段（列）及字段 UUID（支持指定 schemaSnapshotId） | INTEGRATION_READ |
| `intg.list_mappings` | 映射列表 | INTEGRATION_READ |
| `intg.create_mapping` | 新建 DRAFT 状态本体映射（绑定对象类型、字段与链接映射；**激活留控制台人工**） | MAPPING_EDIT |
| `intg.get_mapping_draft` | 读取映射草稿（含乐观锁时间戳） | MAPPING_EDIT |
| `intg.save_mapping_draft` | 保存映射草稿（**激活留控制台人工**） | MAPPING_EDIT |

### 动作组（完整闭环：定义+执行）
| 工具 | 说明 | 所需权限 |
| --- | --- | --- |
| `action.list_types` | 动作类型+参数定义+前置条件 | OBJECT_EXPLORE |
| `action.get_type` | 动作类型完整定义 | OBJECT_EXPLORE |
| `action.get_run` | 执行记录（逐对象结果+副作用状态） | OBJECT_EXPLORE |
| `action.create_type` | 定义动作类型（参数/属性规则/前置条件/webhook 副作用，schema 全枚举） | ACTION_DEFINE |
| `action.update_type` | 更新动作类型定义（版本冲突检测） | ACTION_DEFINE |
| `action.set_type_status` | 启用/禁用动作类型 | ACTION_DEFINE |
| `action.execute` ⚠️ | 执行动作（requestId 幂等；objectIds 或 objectSetId 目标） | ACTION_EXECUTE |
| `action.revert_run` ⚠️ | 回滚一次执行 | ACTION_EXECUTE |
| `action.retry_side_effect` | 重试失败的 webhook 投递 | ACTION_EXECUTE |

⚠️ = `destructiveHint=true`，规范 MCP 客户端会在调用前向用户确认。执行前建议先 `run.resolve_object_set` 预览目标范围（软引导，工具描述已注明）。

## 审计

每次工具调用写入 `audit_event`（`resource_type = MCP_TOOL`，payload 含工具名/参数/耗时/成功与否）。

## 客户端配置示例（Claude Code）

```json
{
  "mcpServers": {
    "whartonto": {
      "type": "http",
      "url": "http://localhost:8080/mcp",
      "headers": {
        "Authorization": "Bearer whonto_xxxxxxxx..."
      }
    }
  }
}
```

Cursor：Settings → MCP → Add HTTP server → `http://localhost:8080/mcp`，添加 `Authorization: Bearer ...` 头（或省略 Authorization 头，通过内置 OAuth 2.1 授权流程登录）。

## 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `WHARTONTO_MCP_ENABLED` | `true` | MCP 端点开关 |
| `WHARTONTO_MCP_RESOURCE_BASE_URI` | `http://localhost:8080` | RFC 9728 元数据与 WWW-Authenticate 中的资源 URI |
| `WHARTONTO_MCP_ANONYMOUS_CATALOG` | `false` | 是否允许未认证客户端读取工具目录（数据调用仍强制 Bearer） |
| `WHARTONTO_OAUTH_ISSUER_URI` | `http://localhost:8080` | 内置 OAuth 2.1 授权服务器对外 issuer 地址 |
| `WHARTONTO_OAUTH_WEB_BASE_URI` | `http://localhost:5173` | 控制台登录与 `/oauth/consent` 页面地址前缀 |

## 技术实现

- 依赖：`io.modelcontextprotocol.sdk:mcp-core` + `mcp-json-jackson2`（0.17.0，兼容 Boot 3.3 的 Jackson 2）+ `spring-boot-starter-oauth2-authorization-server`
- 身份链路：`McpBearerAuthFilter`（PAT / `McpJwtAuthenticator` → `CurrentUser`）→ request attribute → SDK `contextExtractor` → `McpTransportContext` → 工具 handler 内重建 `CurrentUserContext`
- 迁移：`V54__add_api_token_for_mcp.sql`（`api_token` 表）及内置 OAuth 表
- 测试：`McpServerEndToEndTests`、`ApiTokenServiceTests`

## Skills（领域技能包）

MCP 工具给 Agent"手"（48 个原子操作，schema 自描述），技能包教 Agent"方法"（怎么把业务翻译成好模型）。技能包位于仓库根 [skills/](../skills/README.md)，对齐 agentskills.io 开放标准，可直接安装到 Claude Code / Cursor / DSH。
