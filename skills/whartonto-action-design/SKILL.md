---
name: whartonto-action-design
description: >-
  Use when the user asks to design, add, revise, or audit business operations on
  WhartOnto object types — 动作设计、状态流转、审批动作、作废/冻结/冲正、
  动作目录审查、守卫与留痕设计.
  Not for ontology modeling (whartonto-domain-modeling), data access
  (whartonto-data-access), analysis (whartonto-data-analysis), or execution
  (whartonto-action-ops).
compatibility: >-
  MCP（whartonto server）或 REST 直连；需 ACTION_DEFINE（读侧 OBJECT_EXPLORE）；
  动作定义挂在 main 已发布对象类型上；MCP 全部 action.* 工具当前声明 action:execute scope
metadata:
  author: mgdaas
  version: "1.0.0-draft"
---

# WhartOnto 动作设计

把业务流程变成**可执行、可拦截、可追溯**的动作目录；先出整体方案（表 A），用户确认后才编码。

## 0. 定位与产出

- **输入**：发现包（优先）/ 用户直接需求；已发布对象类型与属性。
- **产出**：表 A 整体动作方案 →（确认）→ 表 B 编码映射 → `action.create_type` → `action.get_type` 回读 → 目录验收。
- **不做**：本体建模、数据接入、执行动作；不区分 FDE/用户（内容一致）。

## 1. 输入分诊：有发现包 / 无发现包

| 输入 | 做法 |
| --- | --- |
| 有发现包 | 读包推导（`DERIVATION.md`）；**禁止重复访谈**，只问缺口 |
| 无发现包 | 四问访谈兜底（`METHOD.md`） |
| 发现包缺项 | 列缺口；能问就问，不能问标【假设】；不硬编 |
| 目标类型未发布 | 先回建模：分支 → 提案 → 发布；发布后再定义动作 |

**两阶段时序**：动作只能挂在 main 已发布对象类型上；分支里的新类型/新字段发布后才可用于动作。

## 2. 推导优先（`DERIVATION.md`）

用四问镜头扫发现包：

- **事件问**：流程状态迁移、事件清单 → 动作候选；
- **决策问**：决策点、审批节点、决策表 → 分支/参数/守卫；
- **例外问**：取消/驳回/退票/超时/外部失败/人工绕过 → 异常动作族；
- **角色问**：泳道、责任分配、决策权 → 执行者与权限矩阵。

再用七树逐棵决策（`METHOD.md` D1-D7）：能推的自动定并**标来源**（流程节点/决策行/例外项/证据 ID），不能推的进缺口清单。

## 3. 缺口补问（`RULES.md` §不可推导）

只问会改变守卫/留痕/可逆性的维度，每轮 ≤3 问、给选项：

- 可逆性与补偿策略；外部副作用/通知；合规留痕强度；数值阈值；职责分离；批量规则；未观察到的例外；跨对象操作。

有发现包时，问过的不要再问。

## 4. 平台能力边界（先讲清，避免设计无法落地）

| 业务规则 | 平台可表达性 | 做法 |
| --- | --- | --- |
| 状态/必填 | ✅ `EQ / NE / NOT_NULL` | 直接写 precondition |
| 数值阈值/大小比较 | ❌ 无 GT/LT | 派生枚举字段（如 `amount_band`）+ 上游写入，或查询/外部校验 |
| 角色/职责分离 | ❌ 无角色判断 | 项目权限 + 执行前确认 + 审计；不假装平台能拦 |
| 跨对象唯一/存在性 | ❌ 单目标对象 | 派生标志字段（上游算），或执行前查询/外部校验 |
| 当前用户 = 提交人 | ❌ 无法比较字段 | `CURRENT_USER` 写入 + 审计；职责分离靠流程/确认 |
| 动作创建子对象/写别的对象 | ❌ 只改目标对象属性 | 事件/记录对象由上游或 webhook 写 |
| 删除属性 | ❌ 无删除语义 | 写空值/状态标记；不要声称“清空” |
| 定时/跨动作编排 | ❌ 无调度/事务 | 外部调度、分步执行；`action-ops` 负责 |
| 批量目标 | ≤500；对象集 | `objectIds`（对象 UUID）或 **STATIC** 对象集；DYNAMIC 先 resolve 再传 objectIds |

其他事实：属性是**覆盖式写入**（历史需 append-only 记录对象）；webhook 异步（最多 8 次，仅 DEAD/REJECTED 可重试）；`requestId` 幂等；`revert_run` 只回滚该次运行的属性编辑，不撤销 webhook。

## 5. 表 A：整体动作方案（硬门禁）

每个动作一行：

| 动作 code / 名称 | 目标类型 | 触发角色 | 前置状态 | 守卫（可表达/降级） | 参数 | 写入属性 | 留痕 | 副作用/可逆性 | 来源 | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |

要求：

- 覆盖主干 + 异常族（作废/取消/撤回/退单/冲正/挂起/重开等），不静默删候选；
- 平台不可表达的守卫必须写降级方案，不能假装能拦；
- 可逆性分类（可 revert / 需补偿动作 / 不可逆）；
- 每个动作能回答：谁能做？什么状态能做？做不了给什么理由？做完留什么？
- **表 A 未经用户确认，不得调用 create/update/set_status**。

## 6. 表 B：编码映射

| 动作 | preconditions | propertyRules（valueSource） | parameters | webhooks | status | 回读要点 |
| --- | --- | --- | --- | --- | --- | --- |

- 守卫只写 `EQ / NE / NOT_NULL`；数值/角色/跨对象规则用派生字段或降级说明。
- 写入用 `PARAM / STATIC / CURRENT_USER / SUBMIT_TIME`；`STATIC` 是纯字符串。
- 至少一条 propertyRule 或 webhook（否则 `ACTION_SIDE_EFFECT_REQUIRED`）。
- 编码细节见 `ENCODING.md`；业务规则见 `RULES.md`。

## 7. 编码与回读

1. `action.create_type`（目标为 main 已发布类型）；
2. `action.get_type` 逐项回读：parameters / propertyRules / preconditions / webhooks / status；
3. 不一致 → `action.update_type`（版本检查，冲突返回 `ACTION_TYPE_VERSION_CONFLICT`）；
4. 需要停用 → `action.set_type_status`；不要删除历史动作。

## 8. 模型缺口处理

守卫/留痕/可逆性所需属性、枚举或 append-only 对象缺失时：

- 输出**缺口清单**（缺什么、为什么、影响哪些动作）；
- 交接回建模：分支 → 方案表 → 提案 → 发布；
- 发布后回来补表 A/B；不在动作里用隐藏逻辑硬编。

## 9. 目录完整性验收

- 状态 × 动作矩阵无空洞（每个合法迁移都有动作，每个动作有源状态）；
- 异常路径有落点（不存在“这张单没有对应动作”）；
- CQ 反查：每个 CQ 至少有一个动作/字段支撑；
- 权限矩阵：申请人不能自审、财务与出纳职责分离；
- 幂等：付款/冲正等重复执行有 requestId 或唯一约束策略；
- 命名/治理：code 稳定、动作名业务化、DISABLED 有理由。

## 10. 汇报与错误自纠错

汇报：动作数/异常动作数/平台降级项/模型缺口/待确认项 + 表 A 链接。

| 错误码 | 处置 |
| --- | --- |
| `ACTION_TYPE_INVALID` | 检查必填/参数名/枚举/静态值 |
| `ACTION_PROPERTY_TYPE_MISMATCH` | 属性不在目标类型：回建模补属性 |
| `ACTION_EXPRESSION_INVALID` | PARAM 引用未声明参数：补参数或改映射 |
| `ACTION_SIDE_EFFECT_REQUIRED` | 至少一条 propertyRule 或 webhook |
| `ACTION_TYPE_DUPLICATE` | code 重复：换 code 或 update 已有 |
| `ACTION_TYPE_VERSION_CONFLICT` | 重新 get_type 后重试 |
| `ACTION_TYPE_DISABLED` | 先 set_status 启用 |
| `ACTION_TARGET_LIMIT_EXCEEDED` | 拆批（≤500）或缩小对象集 |
| `ACTION_PARAMS_INVALID` | 参数缺失/类型/枚举不符 |
| `ACTION_TARGET_REQUIRED` | 未解析到目标：检查 objectIds/对象集 |

## 11. 科学纪律

- C 级估算（如“30% 退票”）只能做软规则/指标，不进硬守卫；
- 可逆性必须显式分类，不能默认“都能撤”；
- 每个动作四问缺一不算设计完；
- 不替业务拍板（阈值、他人发票、冲销是否本期做）。

## 12. 红牌

| 想法/行为 | 纠正 |
| --- | --- |
| “先建动作，方案后面补” | 表 A 确认后才编码 |
| “这个守卫平台应该能拦” | 按 §4 核对；不能拦就降级并说明 |
| “审批记录放属性里就行” | 覆盖式写入 → append-only 记录对象 |
| “口头审批不用留痕” | 必须有补录动作 + 方式/补录人/时间 |
| “有发现包还再访谈一遍” | 只问缺口 |
| “把估算写进硬规则” | 标 C 级，做软规则/指标 |
| “动作能顺带创建审批记录” | 平台不支持；交上游/webhook/事件对象 |
| “未发布类型先挂动作” | 发布后再定义 |

## 13. references 索引

`METHOD`（四问/七树/走查）/ `DERIVATION`（发现包推导与缺口）/ `RULES`（守卫/留痕/可逆性）/ `ENCODING`（create_type 字段与回读）/ `PATTERNS`（领域动作族与审查）
