# 动作编码参考（ENCODING）

## 1. `action.create_type` 字段

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `projectId` | ✅ | 项目 UUID |
| `code` | ✅ | 项目内唯一，≤64；snake_case |
| `name` | ✅ | 业务名称 |
| `description` | ❌ | 说明 |
| `targetObjectTypeId` | ✅ | main 已发布对象类型 UUID |
| `status` | ❌ | `ENABLED`（默认）/ `DISABLED` |
| `parameters` | ❌ | 输入参数数组 |
| `propertyRules` | ❌ | 动作写入的属性 |
| `preconditions` | ❌ | 执行前守卫 |
| `webhooks` | ❌ | 异步副作用 |

`propertyRules` 与 `webhooks` **至少有一个**，否则 `ACTION_SIDE_EFFECT_REQUIRED`。

## 2. parameters

```json
[{"name":"reason","label":"驳回原因","type":"enum","required":true,
  "enumValues":["INFO_MISSING","AMOUNT_ERROR","OTHER"]}]
```

- `name` 必须匹配 `[a-zA-Z][a-zA-Z0-9_]*`，不可重复；
- `type`：`string / number / boolean / enum`；enum 必须有 `enumValues`；
- 执行时未声明的参数会报 `ACTION_PARAMS_INVALID`。

## 3. propertyRules

| 字段 | 说明 |
| --- | --- |
| `propertyCode` | 目标类型上已存在的属性 code |
| `valueSource` | `PARAM / STATIC / CURRENT_USER / SUBMIT_TIME` |
| `paramName` | `PARAM` 时必填，引用已声明参数 |
| `staticValue` | `STATIC` 时必填，**纯字符串，按原样写入** |

```json
[
  {"propertyCode":"status","valueSource":"STATIC","staticValue":"PENDING_APPROVAL"},
  {"propertyCode":"submitted_by","valueSource":"CURRENT_USER"},
  {"propertyCode":"submitted_at","valueSource":"SUBMIT_TIME"}
]
```

- `CURRENT_USER` 写执行者用户 UUID；`SUBMIT_TIME` 写服务端时间；
- 空字符串 `""` 是一个值，**不是删除**；平台无删除属性语义；
- 修改 FK 属性时，平台会同步维护对应链接（upsert/清除）；
- 同一动作同一属性不能重复写入。

## 4. preconditions

```json
[{"propertyCode":"status","operator":"EQ","value":"DRAFT"},
 {"propertyCode":"invoice_no","operator":"NOT_NULL"}]
```

- 仅 `EQ / NE / NOT_NULL`；
- EQ/NE 比较的是**有效属性文本**，数字也按文本比较（`500` vs `500.0` 可能不等）；
- 每个目标对象单独判断；失败的 object result 记 `FAILED`，其余对象继续，run 可能 `PARTIAL`；
- 没有数值比较、角色判断、跨对象存在性。

## 5. webhooks

```json
[{"method":"POST","url":"https://example.com/hook","event":"expense.approved",
  "payloadTemplate":"{\"runId\":\"{{actionRunId}}\",\"reason\":\"{{params.reason}}\"}"}]
```

- URL 必须 `https://`；method 默认 POST；
- 异步 outbox；最多 8 次；仅 `DEAD`/`REJECTED` 可 `action.retry_side_effect`；
- 模板可用变量：`{{params.x}}`、`{{objectIdsJson}}`、`{{paramsJson}}`、`{{statsJson}}`、`{{projectId}}`、`{{actionTypeId}}`、`{{actionRunId}}`、`{{requestId}}`、`{{executedAt}}`；
- 无事务：属性先改，webhook 失败不回滚属性。

## 6. 平台事实与坑

| 事实 | 影响 |
| --- | --- |
| 动作只改目标对象属性 + FK 链接 + webhook | 不能创建子对象/写别的对象 |
| 属性覆盖式写入（effective = base + 活跃 edits） | 业务历史需 append-only 记录对象 |
| `staticValue` 纯字符串 | 枚举/日期/数字都按字符串写，注意格式 |
| 无 `update_property` 工具 | 只能 create/update 动作定义 |
| 目标类型须在 main 已发布 | 分支中的新类型/新字段发布后才能挂动作 |
| 批量上限 500 | 对象集 ≤500 或拆批 |
| `objectSetId` 只解析 STATIC 成员 | DYNAMIC 先 `run.resolve_object_set` 再传 objectIds |
| `objectIds` 是对象 UUID | 不是 primaryKey/objectKey |
| `requestId` 必填且幂等 | 同一 requestId 返回已有 run（参数不同也不重跑） |
| `revert_run` 只回滚该 run 属性编辑 | 不回滚 webhook；运行中不可回滚 |
| MCP `action.*` 全要求 `action:execute` scope | 读/定义工具也可能因 scope 失败 |

## 7. 四种编码模式

1. **状态迁移**：`precondition status EQ 源状态` + `propertyRule status STATIC 目标状态`；
2. **审计盖章**：`submitted_by CURRENT_USER` + `submitted_at SUBMIT_TIME`；
3. **参数化原因**：`parameters` 定义 enum + `propertyRule reason PARAM`；
4. **派生守卫**：上游写 `amount_band`，动作 `precondition amount_band EQ EXEC`；
5. **异步通知**：webhook 发事件，不阻塞动作；失败由 `get_run` 查看并人工重试。

## 8. REST 等价端点

| 动作 | 端点 |
| --- | --- |
| 列表/分页 | `GET /api/v1/projects/{projectId}/action-types?q&targetObjectTypeId&enabledOnly&page&size` |
| 详情 | `GET /api/v1/projects/{projectId}/action-types/{typeId}` |
| 创建 | `POST /api/v1/projects/{projectId}/action-types` |
| 更新 | `PUT /api/v1/projects/{projectId}/action-types/{typeId}` |
| 启停 | `POST /api/v1/projects/{projectId}/action-types/{typeId}/status` |
| 执行 | `POST /api/v1/projects/{projectId}/action-types/{typeId}/execute` |
| 运行列表/详情 | `GET /action-runs`、`GET /action-runs/{runId}` |
| 回滚 | `POST /action-runs/{runId}/revert` |
| 副作用 | `GET /action-runs/{runId}/side-effects`、`POST /.../{effectId}/retry` |

## 9. 回读检查单

`action.get_type` 返回后逐项比对表 B：

- [ ] code/name/targetObjectTypeId/status
- [ ] parameters（name/type/required/enumValues）
- [ ] propertyRules（propertyCode/valueSource/paramName/staticValue）
- [ ] preconditions（propertyCode/operator/value）
- [ ] webhooks（method/url/event/payloadTemplate）
- [ ] version（更新后递增）
