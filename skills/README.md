# WHartOnto Agent Skills

面向外部 Agent（Claude Code / Cursor / DSH 等）的 WHartOnto 领域技能包。技能教 Agent **方法**（怎么从业务发现走到可执行、可查询的模型），[whartonto MCP 服务器](../docs/mcp-server.md) 提供**工具**——两者配合使用。

## 技能包（7 个）

| 包 | 角色 | 触发场景 |
| --- | --- | --- |
| `using-whartonto` | 路由：匹配器 + 导航器 | 请求模糊、跨阶段、问“能做什么/从哪开始/到哪了” |
| `fde-problem-to-model` | 发现与定义（FDE 副驾驶 / Agent 直接访谈） | 流程梳理、访谈取证、问题定义、验收、CQ、决策图谱 |
| `whartonto-domain-modeling` | 本体建模 | 建/改对象类型、属性、链接、主键、分支；产出方案表并交接动作候选 |
| `whartonto-action-design` | 动作设计 | 状态流转、审批/作废/冲销、守卫、留痕、动作目录审查 |
| `whartonto-data-access` | 数据接入 | 数据源接入、连接测试、schema 探测、字段映射草稿、查不到数据 |
| `whartonto-data-analysis` | 查询分析 | 统计、趋势、占比、影响面追溯、下钻 |
| `whartonto-action-ops` | 执行运营 | 执行动作、批量审批/作废、撤销、重试失败副作用、查运行记录 |

## 交付链

```
using-whartonto（匹配/导航）
  → fde-problem-to-model（发现包，G0）
  → whartonto-domain-modeling（方案表 + 人工发布，G1）
  → whartonto-action-design（表 A 确认 → 编码，G2）
  → whartonto-data-access（映射草稿 + 人工激活，G3）
  → whartonto-data-analysis / whartonto-action-ops（G4）
  → 可选：交接清单（仅 FDE 场景，G5）
```

关键纪律：

- 单阶段明确直接进对应技能，路由不截胡；
- 下游优先消费上游产物，不重复访谈；
- 动作设计“推导优先、缺口才问、表 A 确认后编码”；
- 数据接入 MCP 到草稿为止，激活/apply 人工；
- 执行不确认不跑，PARTIAL 不静默，revert 不等于恢复快照。

## 安装

```bash
# Claude Code
cp -r skills/{using-whartonto,fde-problem-to-model,whartonto-domain-modeling,whartonto-action-design,whartonto-data-access,whartonto-data-analysis,whartonto-action-ops} ~/.claude/skills/

# DSH：复制到项目的 .agents/skills/ 下
```

前置依赖：已连接 whartonto MCP 服务器。权限按技能：

| 技能 | 权限 |
| --- | --- |
| 建模 | `ONTOLOGY_BRANCH_WRITE` |
| 动作设计 | `ACTION_DEFINE`（读侧 `OBJECT_EXPLORE`） |
| 数据接入 | `INTEGRATION_READ` / `INTEGRATION_MANAGE` / `MAPPING_EDIT` |
| 查询分析 | `object:read` |
| 执行 | `ACTION_EXECUTE` |

## 同步安装副本

修改 `skills/` 后，把 7 个包同步到 DSH 的 `.agents/skills/`：

```bash
node skills/using-whartonto/assets/sync-skills.mjs
```

`verify-routing.mjs` 会比对源目录与安装副本的**内容哈希**，缺文件/多文件/内容不一致都会报错。

不使用软链：本仓库 Windows 环境 `core.symlinks=false`，提交的 symlink 在 Windows 检出时会退化为普通文件；且不同宿主的技能加载器对 symlink 支持不一致。用真实副本 + 同步脚本 + 哈希校验更稳。

## 校验

```bash
node skills/using-whartonto/assets/verify-routing.mjs
```

检查：7 个包目录、frontmatter `name`/`description`、README 包表、路由技能对每个包的引用、`.agents/skills` 安装副本是否一致。
