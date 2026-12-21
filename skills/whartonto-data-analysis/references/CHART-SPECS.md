# 图表规格与单层渲染

图表语义与平台看板卡片一致（KPI / TREND / BREAKDOWN）。多宿主通用性靠**单层选择**：按宿主能力映射定层，只输出那一层；不叠层、不重复同一份数据。

## 单层选择（按宿主能力映射，不做运行时探测）

选层**不做运行时探测**——从会话的系统/运行时上下文识别当前宿主（各宿主自报身份，例如在 runtime context 中写明宿主名），按**宿主是否支持 MCP Apps 扩展**映射定层：

| 宿主能力 | 默认输出 |
| --- | --- |
| 支持 MCP Apps（ChatGPT、Claude Web/桌面、VS Code 等，以宿主自报为准） | **L2** 宿主自动渲染（agent 零渲染动作，见 L2 章节） |
| 支持 A2UI 且用户点名要内联图 | **L1** a2ui 围栏（显式降级形态） |
| 不支持 MCP Apps 的宿主（Claude Code / Codex 等 CLI 形态） | **L0** 结论 + Markdown 表 |
| 宿主识别不出 | L0，正文注明"未识别宿主" |

识别纪律：只认宿主自报身份（runtime context / 系统提示 / 用户明说）；**工具目录带 `_meta.ui.resourceUri` ≠ 宿主会渲染**——那是服务端的 UI 声明，渲染与否取决于宿主是否支持 MCP Apps 扩展。识别不出 → L0。

纪律：

- 用户明确要表格 → 按用户要求覆盖映射表（L0）；
- 图表输出只有表格、a2ui 围栏、宿主自动渲染三种形态，不生成其他形式的图表；
- **禁止同一回答同时输出多层**；同一份数据只出现一次；
- 映射表即决策：定层后不再验证渲染器是否可用，也不输出"降级兜底"的第二层；
- 披露信号（truncated/skipped/(missing)）在所选层呈现一次，数字与聚合返回逐字一致。

## L2：MCP Apps（宿主自动渲染，agent 零渲染动作）

MCP Apps 是 MCP 标准扩展（`io.modelcontextprotocol/ui`）：**服务端**在工具目录声明 `_meta.ui.resourceUri`（UI 模板资源），**宿主**在工具结果上自动渲染交互视图，数据经 `structuredContent` 送达模板。整条链路由服务端与宿主完成，agent 没有任何渲染动作。

Agent 侧规则：

1. **判定**：宿主自报支持 MCP Apps（ChatGPT / Claude Web·桌面 / VS Code 等）→ 默认 L2。无需检查是哪个工具——凡带 UI 声明的工具（当前如 `run.aggregate_objects`），调用后宿主自动附图。
2. **调用**：正常调用工具即可。不获取/不读取 UI 资源、不构造 `structuredContent`（服务端已附带）、不做任何为渲染而生的额外调用。
3. **正文纪律**：**禁止在正文手写任何图表内容**——`mcp-app` 围栏、`a2ui` 围栏、资源 URI、HTML、图表 JSON 都不写。图表已由宿主渲染在工具结果上，正文再写就是同一份数据出现两次。正文只承载：结论先行 1 句 + 取数口径回显 + 关键数字的文字摘要（与聚合返回逐字一致）。
4. **降级**：用户点名"要表格" → L0；用户反馈"没看到图"（说明宿主实际不支持）→ 支持 A2UI 的宿主降 L1（a2ui 围栏）、其他宿主降 L0，并在正文披露一句"宿主未渲染交互图表，改以 X 呈现"。

## 意图 → 卡片映射

| 用户问题形态 | 卡片 | 聚合构造 |
| --- | --- | --- |
| "总量/总额/平均…是多少" | KPI | 1-4 个 metric，无 groupBy |
| "近 N 天/月…趋势/变化" | TREND（折线） | 1 个 metric + groupBy DATE_BUCKET + timeWindow |
| "A 和 B 的趋势对比/两条线" | TREND 多序列 | 每序列一次 aggregate（同窗同粒度），series[] 各序列 |
| "按 XX 分组/各 XX 对比" | BREAKDOWN（横向条） | 1 个 metric + groupBy PROPERTY |
| "各 XX 占比/构成"（分组 ≤8 且无截断） | DONUT（占比环） | 同 BREAKDOWN，slices[] + centerValue/centerLabel |
| "各 XX 占比/构成"（分组 >8 或有截断） | BREAKDOWN + 值尾占比 | groupBy PROPERTY + total 分母 |
| "TOP N / 排名" | BREAKDOWN（横向条） | groupBy PROPERTY + maxBuckets=N（披露截断） |
| "XX 流转/各阶段数量/转化率" | FUNNEL（漏斗） | groupBy PROPERTY(status)，按业务顺序取各级 COUNT |
| "…的明细/清单" | 表格 | search，无聚合 |

规则：一次回答 ≤4 张卡；DONUT 仅当分组 ≤8 且无截断；TREND 的 interval 按窗口选（7d→DAY、30d→DAY、90d→WEEK、qtd→WEEK）；千分位、比率 1 位小数百分比。

## L1：A2UI 围栏协议（v0.9.1，钉版本）——仅 QM 的降级形态

L1 只在 QM 且 L2 不可用/用户点名时使用。围栏语言标签 `a2ui`；载荷为 A2UI v0.9.1 消息序列（JSONL，每行一条消息，每条带顶层 `version` 字段），组件用**本平台分析组件目录**（`assets/whartonto-catalog.json`；宿主未注册该目录时按 A2UI 降级规则只渲染基础组件或显示原始 JSON。目录与组件命名空间 `whartonto.*` 沿用服务端注册的历史标识）。

### 目录组件（五个）

**whartonto.kpi** —— 指标卡组：

```json
{"id":"kpi-1","component":"whartonto.kpi","cards":[
  {"label":"总金额","value":37500,"format":"currency","status":"normal","sub":"14 笔 · 客单价 ¥2,679"},
  {"label":"逾期金额","value":9500,"format":"currency","status":"danger","sub":"⚠ 高于警戒线 ¥3,000"},
  {"label":"订单数","value":410,"format":"number","delta":{"value":0.052,"direction":"up","good":true}}]}
```

props：`cards[]`{label, value(number), format(`number|currency|percent`，percent 按 0-1 比率渲染), status(`normal|warning|danger`), sub?, delta?{value(比率，0.052→▲5.2%), direction(`up|down`), good?(false=警示色)}}；status 由阈值判断（danger=触达警戒，warning=接近）。

**whartonto.trend** —— 趋势线（单/多序列）：

```json
{"id":"trend-1","component":"whartonto.trend",
 "title":"订单金额趋势","subtitle":"近30天 · 按日 · SUM(amount)",
 "points":[{"x":"2026-09-01","y":12000},{"x":"2026-09-02","y":18000}],
 "threshold":{"value":30000,"label":"警戒线"},"objectCount":410}
```

多序列（"对公 vs 个人趋势"）——`series[]` 替代 `points`（二选一）：

```json
{"id":"trend-2","component":"whartonto.trend","title":"对公 vs 个人趋势",
 "series":[{"name":"对公","points":[{"x":"2026-09-01","y":100},{"x":"2026-09-08","y":120}]},
           {"name":"个人","points":[{"x":"2026-09-01","y":40},{"x":"2026-09-08","y":35}]}]}
```

props：`points[]`{x(ISO 日期或桶 key), y(number)}（≤60 点，单序列）；`series[]`{name, points[]}（2-5 序列，多序列对比，x 轴对齐由 agent 保证）；`threshold?`{value,label}；`truncatedEnd?`(`LATEST`) 有则组件渲染披露角标。多序列不渲染点标注值（图例显示各序列末值）。

**whartonto.breakdown** —— 分组对比（横向条）：

```json
{"id":"bd-1","component":"whartonto.breakdown",
 "title":"各等级客户订单金额","subtitle":"SUM(amount) 按客户等级",
 "bars":[{"key":"VIP","value":28000},{"key":"普通","value":9500},{"key":"(missing)","value":0}],
 "truncatedEnd":"TOP","skippedNote":"1 条记录 amount 缺失未计入","total":37500,"objectCount":15}
```

props：`bars[]`{key,value}（≤20；`(missing)` 桶保留原样、灰显）；`truncatedEnd?`(TOP)；`skippedNote?`；`total`（占比分母，值尾渲染占比）；`objectCount?`（副标题渲染 · N objects）。

**whartonto.donut** —— 占比环（分组 ≤8 且无截断时替代 BREAKDOWN 呈占比）：

```json
{"id":"dn-1","component":"whartonto.donut","title":"客户类型构成","subtitle":"COUNT 按 customer_type",
 "slices":[{"key":"对公","value":7506},{"key":"个人","value":2494}],
 "centerValue":"10,000","centerLabel":"客户总数","total":10000}
```

props：`slices[]`{key,value}（2-8 切片；`(missing)` 切片灰显）；`centerValue?`/`centerLabel?`（环心数字/标签，centerValue 有值才渲染环心）；`total?`（图例百分比按 slices 值和计算）；`truncatedEnd?`(TOP)；`skippedNote?`。

**whartonto.funnel** —— 漏斗（状态/阶段流转）：

```json
{"id":"fn-1","component":"whartonto.funnel","title":"订单流转漏斗","subtitle":"订单 · 无过滤 · 各级=状态 COUNT",
 "steps":[{"label":"下单","value":10000},{"label":"支付","value":8000},{"label":"完成","value":6500}]}
```

props：`steps[]`{label,value}（2-12 级，按业务流转顺序，首级为基准 100%，逐级标注相对上一级转化率）；`objectCount?`。

### 完整围栏示例（消息形状以官方 @a2ui/web_core 0.14 校验为准，已实测）

````markdown
```a2ui
{"version":"v0.9.1","createSurface":{"surfaceId":"whartonto-1","catalogId":"https://whartonto.example/catalogs/whartonto/catalog.json"}}
{"version":"v0.9.1","updateComponents":{"surfaceId":"whartonto-1","components":[{"id":"t-1","component":"whartonto.trend","title":"订单金额趋势","subtitle":"近30天 · 按日 · SUM(amount)","points":[{"x":"2026-09-01","y":12000},{"x":"2026-09-02","y":18000}],"threshold":{"value":30000,"label":"警戒线"},"objectCount":410,"truncatedEnd":"LATEST"}]}}
```
````

协议纪律（实测确认的官方形状，不要凭记忆编）：
- **每条消息一行**（JSONL），不允许跨行/缩进排版；
- 每条消息顶层必须带 `"version":"v0.9.1"`（processor 用它选版本适配器）；
- 消息键是 `createSurface` / `updateComponents` / `updateDataModel` / `deleteSurface`（**不是** surfaceUpdate）；
- `createSurface` 只有 `{surfaceId, catalogId}`，**没有 root 字段**——根组件 = 不被任何组件的 child/children 引用的组件（邻接表隐式根）；多个 surface 用不同 surfaceId，一图一 surface；
- catalogId 用 `assets/whartonto-catalog.json` 里的 `$id`（宿主按此 ID 匹配已注册目录）。

写围栏的纪律：**数字与聚合返回逐字一致**（不四舍五入进图、正文报另一个数）；披露 props（truncatedEnd/skippedNote/(missing)）来自结果原样填充，**禁止省略**；surfaceId 每个回答内唯一。

## L0：Markdown 表格（不支持 MCP Apps 的宿主）

```markdown
| 等级 | 订单数 | 金额 | 金额占比 |
| --- | ---: | ---: | ---: |
| VIP | 12 | 28,000 | 74.7% |
| 普通 | 2 | 9,500 | 25.3% |

共 14 个对象 · 无截断 · 1 条记录 amount 缺失未计入
```

表底披露行必须存在（截断/缺失/分母三选一起写"无截断"）。

## 指标 → 图表值字段

聚合返回 `values` 的 key 规则：`COUNT`、`SUM_<property>`、`AVG_<property>`、`CONDITIONAL_COUNT_<property>_<op>_<value>`。按此规则索引，不要猜别的 key。

## 披露信号的呈现（跨层同源）

| 信号 | L2（自动，模板内置） / L1 prop / L0 文案 |
| --- | --- |
| truncatedEnd=LATEST | 宿主模板自动渲染 / `truncatedEnd:"LATEST"` / 「仅展示最近 N 个数据点」 |
| truncatedEnd=TOP | 宿主模板自动渲染 / `truncatedEnd:"TOP"` / 「仅展示计数前 N 的分组」 |
| skippedValues.SUM_x=k | 宿主模板自动渲染 / `skippedNote` / 「k 条记录因 amount 缺失/非数值未计入」 |
| (missing) 桶 | 宿主模板自动渲染 / bars 原样保留 / 图例注「属性缺失」 |
| 占比派生指标 | 宿主模板自动渲染 / `total` 分母 prop / 表底注明分母 |
