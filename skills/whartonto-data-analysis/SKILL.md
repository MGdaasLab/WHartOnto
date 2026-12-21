---
name: whartonto-data-analysis
description: >-
  Use when the user asks to analyze, query, aggregate, or visualize data on WhartOnto —
  数据分析、查询统计、聚合指标、趋势/分组图表、影响面追溯（多跳关联）、下钻明细。
  Covers "按XX统计/近30天趋势/各分类占比/这个供应商影响了哪些订单" style questions.
  Not for ontology modeling (use whartonto-domain-modeling) or data source wiring.
compatibility: MCP（whartonto server）或 REST 直连（references/QUERY-API.md，无 MCP 环境用 curl）；全部只读，需 object:read
metadata:
  author: mgdaas
  version: "1.3"
scope: company
---

# WhartOnto 数据分析查询

自然语言分析问题 → 本体锚定 → 聚合/检索/遍历 → 如实披露的图表与结论。

**总原则：只说本体语言，绝不盲猜。** 属性、枚举值、基数一律来自 `ontology.get_object_type` 的实时自省；查不到就没有，不编造。

## 第一步：定位与自省（每次会话必做）

`identity.whoami` → `project.list`（拿 projectId）→ `ontology.list_object_types` → 对候选类型 `ontology.get_object_type` 取属性清单。

把属性按用途分桶（与平台 Quiver 看板规则一致）：

| 桶 | 数据类型 | 可用作 |
| --- | --- | --- |
| 维度 | string / text / enum / boolean | groupBy=PROPERTY、BREAKDOWN 卡、filters |
| 时间 | date / datetime / timestamp + 系统时间戳 createdAt/updatedAt | groupBy=DATE_BUCKET、timeWindow、TREND 卡 |
| 数值 | integer / long / number / decimal / float / double | SUM / AVG / CONDITIONAL_COUNT 指标 |

## 第二步：意图分类与消歧

三类意图，先判定再动手：

1. **描述性统计**（"按客户等级统计订单金额"/"近30天订单趋势"）→ `run.aggregate_objects`
2. **关系追溯**（"这个供应商影响了哪些在途订单"）→ `run.search_objects` 定位起点 → `run.traverse_objects`
3. **诊断归因**（"为什么华东区逾期率上升"）→ aggregate 分组对比 + traverse 找关联，组合作答

**消歧分级**：
- **影响正确性的歧义必须先问**：状态口径（"有效订单"是哪几个 status 枚举值？）、时间窗口、统计粒度。用户没说且本体有多个候选时，列出枚举值让用户选。
- **仅影响呈现的歧义自行决定并披露**：图表类型、排序方向、Top N。

问题所需属性/链接在本体里不存在时：说明缺什么、建议怎么建，链接 whartonto-domain-modeling skill 反哺建模（顾问模式），不要硬套近似属性。

## 第三步：取数口径回显（执行前，一行）

```
口径：订单(SalesOrder) · 过滤 status ∈ [已支付,已完成] · 时间窗 createdAt 近30天 · 按月分桶 · SUM(amount)
```

锚定对象 + 过滤 + 窗口 + 粒度 + 指标。用户一眼看出 Agent 要怎么取数，错了当场纠正。

## 第四步：执行

工具契约详见 references/QUERY-API.md（含错误码自纠错）。要点：

- **filters**（AND 平铺）够用就用；**OR/NOT/嵌套**用 `where` 表达式（search 专属，二者互斥）。
- 聚合的 **timeWindow** 只有 7d/30d/90d/qtd 四档；自定义区间用 filters 的 GTE/LT 对日期属性表达（ISO 字符串字典序比较）。
- maxBuckets 默认 60，趋势图建议 ≤60，分组对比建议 ≤20。
- **占比/达成率口径**（"已完成订单占比"）：CONDITIONAL_COUNT 仅支持数值属性比较；字符串枚举口径用两次 COUNT（带 filters 与不带）相除，或 groupBy=PROPERTY 取桶值。
- 遍历从 search/get 的 **objectKey**（opaque）出发，不是 primaryKey；maxDepth ≤3。

## 第五步：如实披露（图表的说服力来自诚实）

结果里的信号必须进入图注/正文，不可静默丢弃：

| 信号 | 披露方式 |
| --- | --- |
| `truncated=true` + `truncatedEnd=LATEST` | "仅展示最近 N 个数据点"（更早的被裁掉） |
| `truncated=true` + `truncatedEnd=TOP` | "仅展示前 N 个分组"（长尾被裁掉） |
| `skippedValues` 有值 | "M 条记录因属性缺失/非数值未计入"（缺失分组记为 (missing) 桶） |
| 桶 key 为 `(missing)` | 图例如实展示，不隐藏 |
| `OBJECT_QUERY_TOO_BROAD` | 如实转述"数据量超出当前引擎容量"（仅内存兜底引擎会出现：非 PostgreSQL 或下推开关关闭），不要换算口径硬凑 |

## 第六步：单层渲染（按宿主能力映射定层）

**不做运行时探测**。从会话的系统/运行时上下文识别当前宿主（宿主会自报身份），按**宿主是否支持 MCP Apps** 定层，只输出该层（规则详见 references/CHART-SPECS.md）：

| 宿主 | 输出层 | 形态 |
| --- | --- | --- |
| 支持 MCP Apps（ChatGPT、Claude Web/桌面、VS Code 等） | L2 | 宿主自动渲染工具结果；**正文零图表动作** |
| 支持 A2UI 且点名要内联图 | L1 | ````a2ui` 围栏（降级形态） |
| 其他宿主（Claude Code / Codex 等 CLI） | L0 | 结论先行 + Markdown 表 |
| 识别不出 | L0 | 同上，注明"未识别宿主" |

规则：

- **L2 下 agent 只正常调用工具**：渲染由宿主自动附在工具结果上；**正文禁止手写任何图表内容**（`mcp-app`/`a2ui` 围栏、资源 URI、HTML、图表 JSON 都不写）——写了就是同一份数据出现两次。正文只给：结论先行 1 句 + 口径 + 数字摘要。
- 结论先行 1 句 + 所选层展示；**同一份数据只出现一次**（不又给表、又给图、又给 JSON）。
- **工具目录带 `_meta.ui.resourceUri` ≠ 宿主会渲染**：那是服务端的 UI 声明，渲染与否看宿主是否支持 MCP Apps 扩展；只认宿主自报身份（runtime context / 系统提示 / 用户明说）。
- 图表输出只有表格、a2ui 围栏、宿主自动渲染三种形态，不生成其他形式的图表。
- 用户点名要表格 → L0；用户反馈"图没渲染" → 支持 A2UI 的宿主降 L1、其他宿主降 L0，并披露一句。
- 披露信号（truncated/skipped/(missing)）只在所选层呈现一次；数字与聚合返回逐字一致。

- **行动建议（可选收尾）**：数字触达业务阈值时，`action.list_types` 查可推荐的 ActionType，给出名称+参数模板，**只推荐不执行**（执行需用户明确确认）。

## 能力边界（对用户诚实）

- **能做**：单对象类型的 KPI/趋势/分组 + 时间窗口 + 过滤 + 下钻（桶 key 反查明细）+ 多跳影响面遍历。
- **降级做**：OR 条件（MCP search 的 where，或拆多次调用合并）；占比类口径（两指标相除）；自定义时间区间（GTE/LT）。
- **明确拒绝并解释**：跨实体聚合归因（"按客户的区域统计订单金额"——groupBy 属性必须在订单类型上声明）；建议 traverse 看个体影响面，或反馈建模需求。

## 常见错误自纠错

| 错误 | 动作 |
| --- | --- |
| `ANALYSIS_GROUP_PROPERTY_INVALID` | groupBy 属性不是 string/enum/boolean → 换维度属性（第一步分桶里的） |
| `ANALYSIS_METRIC_PROPERTY_INVALID` | SUM/AVG 用了非数值属性 → 换数值属性或改用 COUNT |
| `ANALYSIS_TIME_WINDOW_INVALID` | range 只接受 7d/30d/90d/qtd → 自定义区间改用 filters GTE/LT |
| `ANALYSIS_DATE_PROPERTY_INVALID` | DATE_BUCKET 属性非日期类型 → 换 date/datetime 属性或 createdAt/updatedAt |
| `OBJECT_QUERY_PROPERTY_INVALID` | filters/where 引用了未声明属性 → 回第一步自省清单核对 |
| `OBJECT_QUERY_OPERATOR_INVALID` | 比较( GT 等)用于字符串、CONTAINS 用于非文本 → 换 EQ/IN 或换属性 |
| `OBJECT_KEY_INVALID` | traverse/get 的 objectKey 须用 search 结果里的 opaque key |
| `OBJECT_QUERY_TOO_BROAD` | 当前请求落到内存兜底引擎（非 PostgreSQL 或下推开关关闭），该对象类型存活对象超过 1 万 → 如实告知，建议缩小对象集合或联系管理员确认部署库 |
| `OAUTH_SCOPE_REQUIRED` / `PROJECT_FORBIDDEN` | 令牌缺 object:read 或无项目权限 → 提示用户，不要重试 |

错误码对 MCP 与 REST 通道一致（REST 详见 references/QUERY-API.md）。
