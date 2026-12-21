# 运营场景手册（PLAYBOOKS）

## 1. 单件状态流转

1. `action.list_types` 找动作 → `get_type` 看参数/守卫；
2. `run.search_objects` 按 primaryKey 取对象，拿 `id`；
3. 确认卡：对象、当前状态、目标状态、参数；
4. `action.execute`（新 requestId）；
5. `get_run` 核对 `SUCCEEDED`；失败按错误码处理。

## 2. 批量审批/推进

1. 明确口径：状态集合、时间窗、排除项；
2. `search_objects` 取样本核对 → 固化 `id` 清单；
3. 确认卡（N、样本、变化、requestId）；
4. 分批 ≤500；首片小批量（如 20）验证；
5. 每片 `get_run` 核对；PARTIAL 逐条处理；
6. 汇总：成功/失败/跳过 + 失败原因。

## 3. 批量作废

1. 先确认作废语义（未履约取消 vs 已履约关闭）、已收货/已付款/已开票处理；
2. 目标：可作废状态集合 + 日期条件 + 排除项；样本核对；
3. 确认卡 + 不可逆说明 + 原因码；
4. 小批量灰度 → 逐片执行；每片新 requestId；
5. 核对：状态回查、数量守恒、误伤检查、下游一致性；
6. 失败/跳过逐条报告；不静默。

## 4. 参数化操作

1. `get_type` 拿参数定义（type/required/enumValues）；
2. 参数值来自用户确认，不自造；
3. 确认卡列出参数值；
4. 执行后 `get_run` 看 `appliedEditCount` 与对象结果。

## 5. 误操作撤销

1. 定位批次：runId（`get_run`）或 REST `/action-runs`（按时间/requestId）；
2. 看 run 状态：运行中不可 revert；完成态才可；
3. 看对象结果与后续编辑：后续动作改过同一属性时，revert 效果可能被覆盖；
4. `action.revert_run`；核对每个对象当前值；
5. 业务撤销（作废/审批）用反向/补偿动作，不用 revert 冒充；
6. 汇报：回滚了哪些、哪些未回滚、剩余影响。

## 6. 失败副作用重试

1. `get_run` 看 `sideEffects`：仅 `DEAD`/`REJECTED` 可重试；
2. `action.retry_side_effect(runId, effectId)`；
3. 再 `get_run` 确认状态；
4. 仍失败：检查目标 URL/网络/签名；必要时人工通知；
5. 属性结果不受 webhook 影响，分别汇报。

## 7. 跨类型联动作业

- 平台无跨动作事务编排：按顺序分别执行；
- 先做只读依赖检查（链接/引用），确认执行顺序；
- 每个动作单独确认卡/requestId；
- 中途失败：记录断点，按补偿/反向顺序处理，不假设原子性；
- 涉及多个对象类型时，分别核对数量与状态。

## 8. 运行记录查看

- MCP：`action.get_run(runId)`；
- REST：`GET /action-runs`（分页/关键词）、`GET /action-runs/{runId}`；
- 关注：status、succeeded/failed、objectResults、sideEffects、reverted。

## 9. 通用核对清单

- [ ] 成功+失败+跳过 = 目标数
- [ ] 状态回查符合预期
- [ ] 误伤/排除项未被包含
- [ ] 副作用状态已确认
- [ ] 审计可追溯（runId/requestId）
- [ ] 失败项有处置建议
