# 执行工具契约（EXECUTION-API）

## 1. MCP 工具

| 工具 | 用途 | 关键参数 |
| --- | --- | --- |
| `action.list_types` | 动作列表（参数 + preconditions；不含 rules/webhooks） | projectId |
| `action.get_type` | 完整定义（parameters/propertyRules/preconditions/webhooks） | projectId, actionTypeId |
| `action.execute` | 执行动作 | projectId, actionTypeId, requestId, params, objectIds 或 objectSetId |
| `action.get_run` | 运行详情（逐对象结果 + 副作用） | projectId, runId |
| `action.revert_run` | 回滚已完成 run 的属性编辑 | projectId, runId |
| `action.retry_side_effect` | 重试 DEAD/REJECTED 副作用 | projectId, runId, effectId |
| `run.search_objects` | 查目标对象 | projectId, objectTypeId, filters/where, size≤200 |
| `run.create_object_set` | 建对象集 | mode=STATIC/DYNAMIC |
| `run.resolve_object_set` | 解析对象集（分页） | objectSetId, page, size≤200 |
| `run.get_object` / `run.traverse_objects` | 按 objectKey 读/遍历 | objectKey |

**MCP 没有 list runs、没有按 requestId 查批次、没有 dry-run、没有批量取消**；这些走 REST/控制台。

## 2. 请求与返回

`action.execute` 请求：

```json
{
  "projectId": "...",
  "actionTypeId": "...",
  "requestId": "2026-10-21-void-po-batch-01",
  "params": {"reason": "OVERDUE_30D"},
  "objectIds": ["<object-uuid>", "..."]
}
```

或 `objectSetId`（仅 STATIC 成员会被解析）。

`ActionRunSummary`：

| 字段 | 说明 |
| --- | --- |
| id / requestId | runId / 幂等键 |
| status | `RUNNING / SUCCEEDED / PARTIAL / FAILED`（库表另有 PENDING） |
| targetSource / targetCount | 目标来源/数量 |
| succeeded / failed | 计数 |
| objectResults[] | `objectId / primaryKey / status(SUCCEEDED/FAILED/SKIPPED) / errorCode / errorMessage / appliedEditCount` |
| sideEffects[] | `id / status / attempts / maxAttempts / lastError` |

## 3. 目标标识

| 标识 | 来源 | 用途 |
| --- | --- | --- |
| `id`（对象 UUID） | `run.search_objects` / `run.get_object` | `action.execute.objectIds` |
| `primaryKey` | 搜索结果 | 业务展示/确认卡 |
| `objectKey` | 搜索结果 | `run.get_object` / `run.traverse_objects` |

对象集：

- `STATIC`：创建时捕获成员，成员 ≤5000；
- `DYNAMIC`：每次 resolve 重新查询；
- `action.execute` 的 `objectSetId` 只读 **STATIC** 成员；DYNAMIC 先 `run.resolve_object_set` 取 `id` 再传 `objectIds`。

## 4. 幂等

- `requestId` 必填、项目内唯一；重复调用返回**已有 run**（即使 params/目标不同）；
- 一个批次一个 requestId；重试同一批次可复用，新批次必须新 ID；
- 并发重复插入由唯一约束兜底，返回胜者。

## 5. REST 等价端点

| 操作 | 端点 |
| --- | --- |
| 动作列表/详情 | `GET /api/v1/projects/{projectId}/action-types`、`/{typeId}` |
| 执行 | `POST /api/v1/projects/{projectId}/action-types/{typeId}/execute` |
| 运行列表/详情 | `GET /api/v1/projects/{projectId}/action-runs`、`/{runId}` |
| 回滚 | `POST /action-runs/{runId}/revert` |
| 副作用 | `GET /action-runs/{runId}/side-effects`、`POST /.../{effectId}/retry` |

## 6. 权限与 scope

- 执行/回滚/重试：`ACTION_EXECUTE`；读：`OBJECT_EXPLORE`；
- MCP 全部 `action.*` 工具声明 `action:execute` scope（含读/定义工具）；
- 项目角色：VIEWER 无执行权限。

## 7. 错误码

| 错误 | 原因 |
| --- | --- |
| `ACTION_TYPE_NOT_FOUND` | 动作不存在/无权限 |
| `ACTION_TYPE_DISABLED` | 动作被停用 |
| `ACTION_PARAMS_INVALID` | 缺参/类型/枚举/未知参数 |
| `ACTION_TARGET_REQUIRED` | 未解析到目标 |
| `ACTION_TARGET_LIMIT_EXCEEDED` | >500 |
| `ACTION_OBJECT_NOT_FOUND` | 目标对象不存在 |
| `ACTION_PUBLISH_CONFLICT` | 对象并发修改 |
| `ACTION_RUN_NOT_FOUND` | runId 不存在 |
| `ACTION_REVERT_UNSUPPORTED_STATE` | run 运行中 |
| `ACTION_SIDE_EFFECT_NOT_FOUND` | effect 不属于 run |
| `ACTION_SIDE_EFFECT_RETRY_UNSUPPORTED` | 非 DEAD/REJECTED |

## 8. 限制

- 无事务回滚：属性先改，webhook 异步；失败不自动恢复；
- `revert_run` 仅回滚自己的 edits，不回滚 webhook；
- 后续动作改过同一属性时，回滚后有效值按剩余 overlay 重算，可能不是“原值”。
