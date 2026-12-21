# 建模决策树

六个高频决策的判定规则。每节：判定规则 + 一正一反示例。

## 1. 对象 vs 属性

**判定规则**：满足任一条 → 独立对象类型：
- 会被多方引用（多个对象要挂它）
- 有独立生命周期（它的存在不依附于某个父实体）
- 自身还要挂属性或链接

全部不满足 → 属性。纯描述且只属于一个实体，永远建成属性。

**"品种"类判据**：值集稳定（≤几十个且不常加新值）→ enum 属性；持续新增、或品种自身要挂属性（如"易患疾病"）→ 字典对象。

- ✅ 正例：`pet` 的 `species` 建为 enum 属性（猫/狗/兔，值集稳定）；`owner` 独立成对象（会被就诊、账单多方引用）。
- ❌ 反例：把 `species` 建成对象类型——为一个稳定小值集引入对象+链接，查询和映射都变重；把 `owner` 建成 `pet` 的 json 属性——无法独立引用、无法挂链接。

## 2. 基数方向（WhartOnto 最易错）

**判定规则**：`ONE_TO_MANY` 的 **source 是"一"端**。先找动词短语里的"一"方，从它命名链接、以它为 source。

- ✅ 正例：客户下单 → `customer`(source, 1) --ONE_TO_MANY--> `order`(target, N)。一个客户多张订单。
- ❌ 反例：写成 `order`(source) --ONE_TO_MANY--> `customer`——语义变成"一个订单多个客户"。若从"多"端看"归属"，正确做法是把 source 换到一端，而不是改语义。

自检口诀：**source 端的对象删一个，target 端会剩下一片**。

## 3. link type vs reference 属性

**判定规则**：满足任一条 → link type：
- 关系本身要表达基数（一对多/多对多）
- 需要从对方反向查询
- 关系要挂元数据（下单时间、数量、审批意见）

仅简单指向且无附加语义 → reference 属性（轻量，dataType 选 reference）。

- ✅ 正例：`order`--`customer` 的归属用 link type（要按客户查订单列表）；`contract` 的 `approver` 若需记录审批时间 → link type；若只是"负责人的 userId"且从不反查 → reference 属性。
- ❌ 反例：订单与客户的一对多关系用 `customer_id` reference 属性承载还想反查客户全部订单——反查无门。

## 4. dataType 选型

| 场景 | 选型 | 说明 |
| --- | --- | --- |
| 值集稳定且小（状态、类型、级别） | enum | ruleJson 写 `{"enumValues":["草稿","待审","通过","驳回"]}` |
| 自由文本 | string | 默认选项 |
| 可运算数量（金额、数量、单价） | number | 不要用 string 存数字 |
| 是/否 | boolean | |
| 日期（无时分秒语义） | date | |
| 时刻（发生时间、审批时间） | datetime | |
| 结构不固定的附加信息 | json | 兜底，不要滥用 |

**何时退回 string**：值集持续膨胀（今天 enum 明天就要加值）；文本只是展示无校验需求。注意：**enum 追加值不是 MCP 可做的操作**（MCP 无 `update_property`，只能控制台人工改），值集可能频繁变动的，一开始就用 string 或建字典对象。

## 5. 主键设计（决定落地顺序）

**判定规则**：`primaryKeyProperty` 必须指向该对象**已存在属性的 code**。因此落地顺序必须：对象 → 属性 → `update_object_type` 设主键。发布校验 `validatePrimaryKeys` 会拦截悬空主键。

业务主键优先：主键决定数据映射的 KEY 角色与物化去重，业务键（单据号、身份证号、工号）能天然防重。无稳定业务键才用代理主键（`id` 等技术键）。

- ✅ 正例：`customer` 建属性 `customer_id`（string）→ `update_object_type` 设 `primaryKeyProperty: customer_id`。
- ❌ 反例：创建对象时就填 `primaryKeyProperty: customer_id` 但该属性尚不存在——悬空主键，校验拦截，分支提交失败。

## 6. 层级/is-a 关系（平台无 subclass 继承）

WhartOnto 对象类型扁平，无父子继承。"海外供应商 is-a 供应商"三类落法：
- 类型少且字段相同 → 一个对象 + type enum（供应商 + supplier_type enum 含"海外/本土"）
- 子类有自身属性/规则 → 字典对象 + 链接（category 对象挂"关税税率"等子类属性）
- 仅分类展示无附加语义 → string 属性存分类码

✅ 正例：员工角色（业务员/主管/仓管/财务）→ employee.role enum，四角色字段相同
❌ 反例：为"海外供应商"单独建对象类型——它与本土供应商共享受大部分属性，查询/映射都翻倍
