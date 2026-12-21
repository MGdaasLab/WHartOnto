# REST API 参考（无 MCP 环境的等效调用）

本文件让只支持 CLI（无 MCP 客户端）的 agent 用 curl 完成与 MCP 工具等效的建模操作。MCP 工具与 REST 端点共享同一套领域 Service、权限校验与错误码。

## 通用约定

### 环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `$WHARTONTO_BASE_URL` | `http://localhost:8080` | API 根地址 |
| `$WHARTONTO_TOKEN` | （无） | 个人访问令牌（PAT），`whonto_` 前缀（形如 `whonto_<43位>`），在控制台「个人设置 → 访问令牌」创建，明文仅返回一次 |

**认证方式**：`Authorization: Bearer $WHARTONTO_TOKEN`（PAT，覆盖 `/api/v1/**` 与 `/mcp` 同一套令牌）。

- **PAT scope 门禁**（与 MCP 通道同语义）：令牌受限时，REST 请求按路径域要求对应 scope——读操作要 `<domain>:read`、写操作（POST/PUT/PATCH/DELETE）要 `<domain>:write`，如 `GET /api/v1/projects` 需 `project:read`，`POST .../ontology/branches` 需 `ontology:write`。缺失时返回 403 + `OAUTH_SCOPE_REQUIRED`。建议为建模任务创建含 `mcp profile project:read ontology:read ontology:write` 的令牌。
- 无 `Authorization` 头时走浏览器会话 cookie（`WHARTONTO_SESSION`），PAT 与会话并存时 PAT 优先。
- 旧版服务（PAT 仅覆盖 `/mcp`）上本通道会 401——届时退回会话 cookie：`-b 'WHARTONTO_SESSION=...'`（可由 `POST /api/v1/auth/session` 换取）。

### 响应 envelope

所有端点（含 HTTP 4xx/5xx）返回同一 envelope：

```json
{"success": true, "data": {...}, "errorCode": null, "message": null, "timestamp": "2026-10-09T12:00:00"}
```

- 业务错误：`success=false` + `errorCode` + `message`，**错误码与 MCP 工具完全一致**（如 `ONTOLOGY_BRANCH_NOT_OPEN`、`ACTION_TYPE_DUPLICATE`），自纠错表两个通道通用。
- HTTP 4xx/5xx 时 body 仍是该 envelope（`GlobalExceptionHandler` 统一翻译），解析响应先看 `success` 再看 `data`。
- 常见通用错误：`VALIDATION_FAILED`（请求体校验失败）、`PROJECT_NOT_FOUND` / `PROJECT_FORBIDDEN`（项目不存在或当前角色无权限）、`INTERNAL_ERROR`。

### MCP 工具 ↔ REST 对照表

| MCP 工具 | REST 端点 |
| --- | --- |
| `project.list` | `GET /api/v1/projects` |
| `identity.whoami` | REST 无对应；替代：`GET /api/v1/auth/me`（会话用户摘要），或从 `GET /api/v1/projects` 的 role 字段推断项目角色 |
| `ontology.list_object_types` | `GET /api/v1/projects/{projectId}/ontology/object-types`（**REST 无 includeProperties**，属性需按类型单独查，见第 2 节） |
| `ontology.get_object_type` | `GET /api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}` |
| （取属性） | `GET /api/v1/projects/{projectId}/ontology/object-types/{objectTypeId}/properties` |
| `ontology.list_link_types` | `GET /api/v1/projects/{projectId}/ontology/link-types` |
| `ontology.list_branches` | `GET /api/v1/projects/{projectId}/ontology/branches` |
| `ontology.create_branch` | `POST /api/v1/projects/{projectId}/ontology/branches` |
| `ontology.list_commits` | `GET /api/v1/projects/{projectId}/ontology/branches/{branchId}/commits` |
| `ontology.create_object_type` / `create_property` / `create_link_type` / `update_object_type` | **REST 直写端点不带 branchId，直写 main**。分支工作流的正确路径：`POST /api/v1/projects/{projectId}/ontology/branches/{branchId}/commits` 提交结构化 diff（**关键差异，见第 7 节**） |
| （提案/审批/发布） | REST 刻意不开 proposal/approve/publish；人工在控制台完成（与 MCP 一致） |

## 1. 项目列表（定位 projectId）

```bash
curl -s "$WHARTONTO_BASE_URL/api/v1/projects" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"
```

成功响应 `data`（数组，字段 id/code/name/status/role 等）：

```json
[
  {
    "id": "10000000-0000-0000-0000-000000000001",
    "code": "WHONTO",
    "name": "示例项目",
    "status": "ACTIVE",
    "role": "PROJECT_ADMIN"
  }
]
```

| 错误码 | 含义 |
| --- | --- |
| 401 未认证 | PAT/会话缺失或失效，见「通用约定」 |
| 403 `OAUTH_SCOPE_REQUIRED` | 令牌缺该路径所需 scope（读 `project:read`/写 `project:write`），见「通用约定」PAT scope 门禁 |

## 2. 对象类型列表

```bash
curl -s "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/object-types" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"
```

成功响应 `data`（数组；**无 includeProperties 参数**，需要属性时对每个类型调第 3 节端点）：

```json
[
  {
    "id": "3f2a7c10-1111-4a2b-9c3d-5e6f70819200",
    "code": "customer",
    "name": "客户",
    "description": null,
    "primaryKeyProperty": "customer_no",
    "status": "PUBLISHED",
    "createdAt": "2026-10-09T10:00:00",
    "updatedAt": "2026-10-09T10:00:00"
  }
]
```

## 3. 对象类型详情 / 属性列表

```bash
# 单个对象类型（详情）
curl -s "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/object-types/$OBJECT_TYPE_ID" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"

# 该类型的属性列表（REST 单独端点）
curl -s "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/object-types/$OBJECT_TYPE_ID/properties" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"
```

成功响应 `data`（属性数组）：

```json
[
  {
    "id": "7c1d2e34-2222-4b3c-8d4e-9f0a1b2c3d40",
    "objectTypeId": "3f2a7c10-1111-4a2b-9c3d-5e6f70819200",
    "code": "customer_no",
    "name": "客户编号",
    "dataType": "string",
    "required": true,
    "ruleJson": "{}",
    "sortOrder": 0,
    "createdAt": "2026-10-09T10:00:00",
    "updatedAt": "2026-10-09T10:00:00"
  }
]
```

## 4. 分支列表

```bash
curl -s "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/branches" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"
```

成功响应 `data`（数组；只认 `status="OPEN"` 的分支可接收建模提交）：

```json
[
  {
    "id": "9a8b7c6d-3333-4d5e-9f0a-1b2c3d4e5f60",
    "name": "sales-model",
    "description": "销售域建模",
    "status": "OPEN",
    "baseVersionNo": 3,
    "createdAt": "2026-10-09T09:00:00",
    "updatedAt": "2026-10-09T09:00:00"
  }
]
```

## 5. 创建分支

```bash
curl -s -X POST "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/branches" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name": "sales-model", "description": "销售域建模分支"}'
```

成功响应 `data`（同第 4 节单个分支结构，`status` 为 `"OPEN"`）：

```json
{
  "id": "9a8b7c6d-3333-4d5e-9f0a-1b2c3d4e5f60",
  "name": "sales-model",
  "description": "销售域建模分支",
  "status": "OPEN",
  "baseVersionNo": 3,
  "createdAt": "2026-10-09T09:00:00",
  "updatedAt": "2026-10-09T09:00:00"
}
```

| 错误码 | 含义与处置 |
| --- | --- |
| `ONTOLOGY_BRANCH_NAME_EXISTS` | 已存在同名 OPEN 分支；`GET .../branches` 找到它复用，或换名重试 |
| 403 `OAUTH_SCOPE_REQUIRED` | 令牌缺 `ontology:write`（POST 为写操作）；换带该 scope 的令牌 |

## 6. 分支提交列表

```bash
curl -s "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/branches/$BRANCH_ID/commits" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN"
```

成功响应 `data`（数组；`commitNo` 递增，`diffJson` 是提交时的结构化 diff）：

```json
[
  {
    "id": "1b2c3d4e-4444-4e5f-8a9b-0c1d2e3f4a50",
    "branchId": "9a8b7c6d-3333-4d5e-9f0a-1b2c3d4e5f60",
    "commitNo": 1,
    "title": "新增对象：合同",
    "description": null,
    "diffJson": "{\"changes\":[...]}",
    "createdBy": "00000000-0000-0000-0000-000000000001",
    "createdAt": "2026-10-09T09:05:00"
  }
]
```

建模完成后用本端点核对每个 change 是否落盘（对应 SKILL.md 第四步的 `ontology.list_commits` 核对）。

## 7. 分支建模（关键差异：提交结构化 diff）

**这是 REST 与 MCP 最大的差异，务必先读。**

REST 的直写端点 —— `POST /object-types`、`POST /object-types/{objectTypeId}/properties`、`POST /link-types`、`PATCH /object-types/{objectTypeId}` —— **不带 branchId，直写 main 工作模型**。而 MCP 的四个建模写工具都要求 branchId 并落分支 commit（WHONTO-101 分支工作流）。无 MCP 时遵循分支工作流的正确路径是：

> **`POST /api/v1/projects/{projectId}/ontology/branches/{branchId}/commits`** —— 提交结构化 diff，由人工在控制台走提案→审批→发布后才应用到 main。

请求体（`diffJson` 是**字符串化**的 diff 对象）：

```json
{ "title": "新增对象：合同", "description": "销售域第一批实体", "diffJson": "{\"changes\":[...]}" }
```

`diffJson` 解析后的结构：

```json
{
  "changes": [
    { "id": "<change UUID>", "type": "object.create", "entityId": "<实体 UUID>", "entityName": "合同",
      "before": null, "after": { }, "summary": "新增对象：合同" }
  ]
}
```

- change 字段：`id`（change UUID，同 id 视为同一变更的演进版本）、`type`、`entityId`、`entityName`、`before`、`after`、`summary`。
- `type` ∈ `object.create` / `object.update` / `property.create` / `link.create`（另有 delete/update 变体与 `layout.update`，由控制台产生）。
- 发布时 DiffApplier 的应用顺序：`object.create` 先于 `property.create` / `link.create` —— 同一分支内先建对象、再在同批或后续 commit 里引用它，是合法建模序列。

### 7.1 object.create 完整示例

```bash
curl -s -X POST "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/branches/$BRANCH_ID/commits" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN" \
  -H "Content-Type: application/json" \
  -d @- <<'EOF'
{
  "title": "新增对象：合同",
  "description": "销售域核心单据",
  "diffJson": "{\"changes\":[{\"id\":\"5e6f7a8b-5555-4f60-9a1b-2c3d4e5f6a70\",\"type\":\"object.create\",\"entityId\":\"3f2a7c10-1111-4a2b-9c3d-5e6f70819200\",\"entityName\":\"合同\",\"before\":null,\"after\":{\"id\":\"3f2a7c10-1111-4a2b-9c3d-5e6f70819200\",\"code\":\"contract\",\"name\":\"合同\",\"description\":\"销售合同\",\"primaryKeyProperty\":null,\"status\":\"DRAFT\"},\"summary\":\"新增对象：合同\"}]}"
}
EOF
```

`after` 字段：`id`（UUID，**发布时即工作模型主键，需自己生成**）、`code`、`name`、`description?`、`primaryKeyProperty?`（指向已存在属性 code）、`status` 固定 `"DRAFT"`。对象类型没有 icon 字段（多余键发布时被忽略）。

### 7.2 property.create 完整示例

```bash
curl -s -X POST "$WHARTONTO_BASE_URL/api/v1/projects/$PROJECT_ID/ontology/branches/$BRANCH_ID/commits" \
  -H "Authorization: Bearer $WHARTONTO_TOKEN" \
  -H "Content-Type: application/json" \
  -d @- <<'EOF'
{
  "title": "合同新增属性：状态",
  "description": "状态机字段，枚举见 ruleJson",
  "diffJson": "{\"changes\":[{\"id\":\"6f7a8b9c-6666-4a70-8b2c-3d4e5f6a7b80\",\"type\":\"property.create\",\"entityId\":\"7c1d2e34-2222-4b3c-8d4e-9f0a1b2c3d40\",\"entityName\":\"状态\",\"before\":null,\"after\":{\"id\":\"7c1d2e34-2222-4b3c-8d4e-9f0a1b2c3d40\",\"objectTypeId\":\"3f2a7c10-1111-4a2b-9c3d-5e6f70819200\",\"code\":\"status\",\"name\":\"状态\",\"dataType\":\"enum\",\"required\":true,\"ruleJson\":\"{\\\"enumValues\\\":[\\\"待审\\\",\\\"已审\\\",\\\"已作废\\\"]}\",\"sortOrder\":1},\"summary\":\"新增属性：状态\"}]}"
}
EOF
```

`after` 字段：`id`（UUID，自生成）、`objectTypeId`、`code`、`name`、`dataType`（string|number|boolean|date|datetime|enum|reference|json）、`required`、`ruleJson`（enum 类型放 `enumValues`）、`sortOrder`。

### 7.3 link.create 完整示例

`after` 字段：`id`、`code`、`name`、`description?`、`sourceObjectTypeId`、`targetObjectTypeId`、`cardinality`（ONE_TO_ONE|ONE_TO_MANY|MANY_TO_ONE|MANY_TO_MANY）、`ruleJson`。

```json
{
  "id": "8a9b0c1d-7777-4b80-9c3d-4e5f6a7b8c90",
  "code": "customer_contracts",
  "name": "客户的合同",
  "description": null,
  "sourceObjectTypeId": "3f2a7c10-0000-4a2b-9c3d-5e6f70819200",
  "targetObjectTypeId": "3f2a7c10-1111-4a2b-9c3d-5e6f70819200",
  "cardinality": "ONE_TO_MANY",
  "ruleJson": "{}"
}
```

### 7.4 object.update（设主键）

设主键 = `object.update`，`entityId` 指向对象类型 UUID，`after` **只带变更字段**：

```json
{
  "id": "9b0c1d2e-8888-4c90-8d3e-5f6a7b8c9d01",
  "type": "object.update",
  "entityId": "3f2a7c10-1111-4a2b-9c3d-5e6f70819200",
  "entityName": "合同",
  "before": { "primaryKeyProperty": null },
  "after": { "primaryKeyProperty": "contract_no" },
  "summary": "设置主键：contract_no"
}
```

成功响应 `data`（单个 commit，结构同第 6 节）：

```json
{
  "id": "1b2c3d4e-4444-4e5f-8a9b-0c1d2e3f4a50",
  "branchId": "9a8b7c6d-3333-4d5e-9f0a-1b2c3d4e5f60",
  "commitNo": 2,
  "title": "新增对象：合同",
  "description": "销售域核心单据",
  "diffJson": "{\"changes\":[...]}",
  "createdBy": "00000000-0000-0000-0000-000000000001",
  "createdAt": "2026-10-09T09:06:00"
}
```

### 7.5 错误码

| 错误码 | 含义与处置 |
| --- | --- |
| `ONTOLOGY_BRANCH_NOT_OPEN` | 分支非 OPEN（已合并/已过期）；`GET .../branches` 找 OPEN 分支或新建 |
| `ONTOLOGY_COMMIT_DIFF_EMPTY` | `changes` 为空数组；diff 必须至少含一个 change |
| `ONTOLOGY_COMMIT_DIFF_INVALID` | diffJson 不是合法 JSON / changes 非数组 / type 不支持 / 必填字段缺失 / id 非 UUID；对照 7.1-7.4 修正结构 |


## 8. 动作定义与执行（已迁出）

动作定义见 `whartonto-action-design`（ENCODING/RULES），执行见 `whartonto-action-ops`；本包不再覆盖动作字段、回读与执行端点。
