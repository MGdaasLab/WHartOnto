---
name: whartonto-domain-modeling
description: >-
  Use when the user asks to create, design, or improve an ontology data model on WhartOnto —
  建模、建对象类型、设计本体、把业务模型/业务流程落地、梳理业务实体与关系、
  从业务叙述/流程描述提炼概念与关系.
  Consumes a discovery pack when available; outputs a scheme table + branch commits,
  then hands action candidates to whartonto-action-design.
  Not for defining/executing actions, wiring data sources, or bulk queries.
compatibility: >-
  MCP（whartonto server）或 REST 直连（references/REST-API.md）；
  建模需 ONTOLOGY_BRANCH_WRITE；动作定义/执行不在本包（交 action-design / action-ops）
metadata:
  author: mgdaas
  version: "2.1"
---

# WhartOnto 领域建模

业务叙述/发现包 → 本体方案表 → 分支提交 → 人工发布 → 动作候选交接。

## 0. 位置与输入

- **上游**：`fde-problem-to-model` 的发现包（首选）；或用户给的具体 brief。
- **本包**：对象/属性/链接/主键/分支/commit。
- **下游**：`whartonto-action-design`（动作候选 + 已发布类型）、`whartonto-data-access`（数据源线索）。
- **不做**：动作定义、执行、数据接入、查询。

输入分诊：

| 输入 | 做法 |
| --- | --- |
| 有发现包 | 读包：流程/决策/例外/角色/数据线索/实体关系动作候选；方案表引用来源，缺项列缺口 |
| 具体型（实体关系已明确） | 复述理解 + `DECISIONS.md` 质检，直进方案表 |
| 模糊型 | 最小澄清（CQ + 场景）；复杂域建议先走发现包，不在本包重复完整访谈 |
| 无发现包但需流程梳理 | 交回 `fde-problem-to-model`，不自行补访谈/证据 |

## 1. 方案表三件套（硬门禁）

1. **概念清单**：| 对象类型 | 属性（主键★） | 动作候选 |
   - 动作候选只写**名称**（提交/通过/驳回/撤回/作废/冲销等），标“候选，交动作设计”；
   - **不写**守卫、参数、写入属性、留痕、可逆性——这些归 `whartonto-action-design`；
   - 凡状态 enum 必列动作候选（至少覆盖状态迁移与常见例外），确无写“无”。
2. **关系矩阵**：| 链接 | source→target | 基数 | 语义性质备注 |
3. **CQ 清单**：能力问题全集 + must/nice。

表下附：假设清单（含默认补全）、数据源线索、拟用分支名。

**CQ 反向走查（出表必做）**：逐条 CQ 口头答——要回答它需要哪些概念/属性/关系？答不出的当场补；无任何 CQ 用到的概念，质疑是否过度建模。

## 2. 确认门禁

方案表须用户确认；**未经确认不得调用任何 ontology 写工具**。本包不调用 `action.*` 写工具（`create_type`/`update_type`/`set_type_status`）。

## 3. 建模（确认后不再问）

顺序（原因见 `DECISIONS.md` #5）：

```
ontology.create_branch（或复用 OPEN 分支）
→ ontology.create_object_type ×N（先不填主键）
→ ontology.create_property ×N（enum 带值集）
→ ontology.update_object_type 设主键（属性已存在）
→ ontology.create_link_type ×N
→ ontology.list_commits 核对
```

无 MCP 环境按 `REST-API.md` 用 curl；REST 分支建模必须走 `POST branches/{branchId}/commits` 提交 diff，直写端点会落到 main。

边界：`*_CODE_EXISTS` 换名重试并汇报；必需属性自补——不回来问。权限/分支不可纠错、增删已确认实体、改基数——停下来问。

## 4. 发布与交接（G1 → G2）

1. 建模完成 → 用户在控制台 **提案 → 审批 → 发布**（MCP/REST 不开放，Agent 不代做）；
2. 发布后**交接 `whartonto-action-design`**，携带：
   - 已发布对象类型清单、属性、主键、枚举；
   - 发现包（流程/决策/例外/角色/数据线索/动作候选）；
   - 模型缺口清单（见 §5）；
3. 动作设计负责：推导/补问 → 整体动作方案（表 A）→ 用户确认 → 编码（表 B）→ `get_type` 回读；
4. 本包**不**定义动作、不调用 `action.create_type`、不做动作回读；
5. 破坏性执行交 `whartonto-action-ops`。

## 5. 模型缺口

发现/动作设计需要的以下内容，在本包列缺口并走分支→提案→发布：

- append-only 审批/流转记录对象（属性覆盖式写入，历史需要独立对象）；
- 守卫需要的派生字段/枚举（如 `amount_band`，由上游写入）；
- 缺失属性、FK、链接、主键；
- 会膨胀的 enum → 字典对象（`DECISIONS.md` #4）。

不在动作里用隐藏逻辑硬补；缺口发布后再进动作设计。

## 6. 汇报

```
commit 清单（分支/对象/属性/链接/主键）
动作候选（名称列表，交 action-design）
模型缺口（阻断项）
发布指引（提案→审批→发布；发布后回来做动作设计）
```

## 7. 错误自纠错

| 错误 | 动作 |
| --- | --- |
| `MCP_ARGUMENT_REQUIRED: branchId` | 先 `ontology.create_branch` |
| `ONTOLOGY_BRANCH_NOT_FOUND` / `NOT_OPEN` | `ontology.list_branches` 找 OPEN 分支或新建 |
| `*_CODE_EXISTS` | 换 code 重试一次并汇报 |
| 主键悬空 / `validatePrimaryKeys` | 顺序：对象→属性→设主键 |
| enum 缺值集 | `create_property` 的 ruleJson 带 values |
| 权限不足 / `PROJECT_FORBIDDEN` | 停，找管理员；不绕过 |
| 改已有枚举值 | MCP 无工具，人工控制台 |

## 8. references 索引

`DECISIONS`（六棵决策树）/ `ARCHETYPES`（业务原型 + 动作候选名称）/ `ELICITATION`（建模提炼规则）/ `ANTI-PATTERNS`（反模式 + 检查单）/ `REST-API`（无 MCP 时 curl 等价端点）
