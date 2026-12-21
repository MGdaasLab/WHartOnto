---
name: whartonto-action-ops
description: >-
  Use when the user asks to execute business operations on WhartOnto objects —
  执行动作、批量审批/作废/冻结、撤销运行、重试失败副作用、查运行记录.
  Not for defining actions (whartonto-action-design), ontology modeling, or analysis.
compatibility: >-
  MCP（whartonto server）或 REST 直连；需 ACTION_EXECUTE；
  破坏性操作，执行前必须向用户确认范围与后果
metadata:
  author: mgdaas
  version: "1.0.0-draft"
---

# WhartOnto 动作运营（面向用户）

把用户意图变成一次**可确认、可审计、可核对**的动作执行；不确认不执行，不静默部分成功。

## 0. 定位与边界

- 做：执行、核对、撤销、失败重试、查运行记录；面向业务用户。
- 不做：定义动作（交 `whartonto-action-design`）、建模、只读分析。
- **不直接改库/源系统**：只通过 main 已发布且 ENABLED 的动作执行。

## 1. 主线

```
自省（我是否在猜？）→ 意图分诊 → 动作匹配 → 目标锁定 → 确认卡 → 执行 → 核对与补偿
```

## 2. 确认强度

| 规模 | 要求 |
| --- | --- |
| 1 件 | 对象 + 变化 + 参数，用户确认 |
| 2-20 件 | 确认卡 + 5 条样本（primaryKey） |
| 21-500 件 | 确认卡 + 样本 + 用户**打字确认**（“确认执行 N 条”） |
| >500 件 | 拆批（每批 ≤500）或缩小对象集；不得单次超限 |
| 不可逆/冲销/作废 | 额外风险说明 + 原因；必要时二次确认 |

没有确认 → 不调用 `action.execute`。

## 3. 动作与目标

1. `action.list_types` / `action.get_type`：确认动作存在、`ENABLED`、目标类型、参数、preconditions、webhooks；
2. 目标用 `run.search_objects`：返回 `id`（对象 UUID）、`primaryKey`、`objectKey`；
3. `action.execute` 的 `objectIds` 必须传 **对象 UUID（id）**，不能传 primaryKey/objectKey；
4. 批量可建 **STATIC** 对象集（冻结成员）：`run.create_object_set(mode=STATIC)`；DYNAMIC 先 `run.resolve_object_set` 再传 `objectIds`（execute 只读 STATIC 成员）；
5. 执行前把目标 ID 清单固化（快照），执行中不重新查询、不追加。

## 4. 确认卡

```
【动作】<name> (<code>) · actionTypeId
【目标】<N> 个对象 · 样本：<5 个 primaryKey>
【变化】<属性: 旧→新 / 参数>
【守卫】<preconditions>
【副作用】<webhooks / 通知>
【可逆性】revert_run 可回滚 / 需补偿 / 不可逆
【requestId】<唯一批次号>
【范围】<筛选条件 + 快照时间>
```

## 5. 执行

- `requestId` 必填，项目内唯一；**同一 requestId 返回已有 run（即使参数不同）**，不要复用；
- `action.execute` 目标 ≤500；返回 `ActionRunSummary`（runId/status/succeeded/failed/objectResults/sideEffects）；
- 逐对象结果：`SUCCEEDED / FAILED / SKIPPED`；run 状态 `SUCCEEDED / PARTIAL / FAILED`；
- **PARTIAL 不自动回滚**：成功对象已改，失败对象未改；逐条报告，按需补偿/重试；
- webhook 异步：run 成功不代表通知成功；`action.get_run` 看 side effects；
- 没有 dry-run API：用 search/resolve/样本预览代替，不承诺“试运行写 0 条”。

## 6. 撤销与补偿

| 场景 | 做法 |
| --- | --- |
| 技术回滚（刚执行的属性编辑） | `action.revert_run(runId)`：仅完成态；回滚该 run 的 edits；**不回滚 webhook**；后续动作改过同一属性时效果可能被覆盖 |
| 业务撤销（刚作废/审批） | 反向动作（恢复/重开）或补偿动作（冲销）；不是 revert_run |
| 部分失败 | 只对成功对象考虑回滚；失败对象无 edits |
| 找不到批次 | REST `GET /action-runs?q=` 或按时间/requestId 查；MCP 无 list-runs |

`revert_run` 不是“恢复快照”：它移除本次运行的属性编辑，按剩余 overlay 重算；先 `get_run` 确认对象与当前状态。

## 7. 平台语义速查

| 项 | 事实 |
| --- | --- |
| 批量上限 | 单次 500 个目标 |
| 对象集 | STATIC 冻结成员（≤5000）；DYNAMIC 每次 resolve；execute 只读 STATIC |
| 目标标识 | `objectIds`=对象 UUID；`primaryKey`=业务键；`objectKey`=不透明键（get/traverse 用） |
| 幂等 | `requestId` 项目内唯一；重复返回已有 run |
| 状态 | run：SUCCEEDED/PARTIAL/FAILED；对象：SUCCEEDED/FAILED/SKIPPED |
| 副作用 | webhook 异步，最多 8 次；仅 DEAD/REJECTED 可重试；无事务回滚 |
| 动作状态 | 必须 ENABLED，且挂在 main 已发布类型 |
| 权限 | `ACTION_EXECUTE`；读 `OBJECT_EXPLORE`；MCP action.* 要求 `action:execute` scope |

## 8. 错误自纠错

| 错误码 | 处置 |
| --- | --- |
| `ACTION_TYPE_NOT_FOUND` / `ACTION_TYPE_DISABLED` | 重新 list；启用或换动作 |
| `ACTION_TARGET_REQUIRED` | 未解析到目标：检查 objectIds/对象集 |
| `ACTION_TARGET_LIMIT_EXCEEDED` | 拆批（≤500） |
| `ACTION_PARAMS_INVALID` | 按 get_type 补参数/类型/枚举 |
| `ACTION_OBJECT_NOT_FOUND` | 对象不存在/已删：从清单移除并报告 |
| `ACTION_PUBLISH_CONFLICT` | 对象被并发修改：重查后重试或跳过 |
| `ACTION_RUN_NOT_FOUND` | runId 错：REST 查列表 |
| `ACTION_REVERT_UNSUPPORTED_STATE` | run 仍在运行：等结束 |
| `ACTION_SIDE_EFFECT_RETRY_UNSUPPORTED` | 仅 DEAD/REJECTED 可重试 |

## 9. 汇报模板

```
runId / requestId / action / status
succeeded / failed / skipped / total
失败明细（primaryKey + errorCode + 建议）
side effects（PENDING/DEAD/REJECTED）
是否回滚/补偿、剩余待办
```

## 10. 红牌

| 想法/行为 | 纠正 |
| --- | --- |
| “用户说了全部，直接执行” | 先确认口径、目标清单、确认卡 |
| “先跑一批看看” | 先预览/样本/确认；无 dry-run |
| 直接改库/源系统 | 只能走已发布动作 |
| “PARTIAL 也算成功” | 逐条报告失败，不静默 |
| 复用 requestId 重跑新批次 | 每个批次新 ID；重复返回旧 run |
| “revert 万能恢复” | 只回滚属性 edits，不回滚 webhook；业务撤销用反向/补偿 |
| 超过 500 一次跑 | 拆批 |
| 用 primaryKey/objectKey 当 objectIds | 用 search 返回的 `id` |
| 在未发布类型上执行 | 先发布 |

## 11. references 索引

`EXECUTION-API`（工具/字段/对象集/REST）/ `SAFETY`（确认卡/分批/幂等/PARTIAL/撤销边界）/ `PLAYBOOKS`（单件/批量/撤销/重试场景）
