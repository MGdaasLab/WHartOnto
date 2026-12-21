# WHartOnto MCP 工具体系方案 v2（全闭环版）

> 版本：v2.0（2026-09-23）
> 前置：阶段1 已交付（6 个只读工具 + PAT/OAuth 双轨认证，见 `docs/mcp-server.md`）
> 本文取代原阶段2任务卡中"写操作工具"的范围描述，扩展为**项目管理到动作执行的全闭环工具体系**。

---

## 一、现状问题诊断

### 1.1 覆盖面（对照 34 个 Controller 约 120 个端点）

平台完整业务闭环：

```
项目/成员管理 → 本体建模 → 分支/提案/发布 → 数据源接入 → 数据集物化
→ 字段映射 → 管道运行 → 对象查询/聚合/漏斗 → 分析上下文/看板
→ 动作定义 → 动作执行(副作用/回滚) → 血缘 → 审计
```

阶段1 仅 6 个只读工具，主要断点：

- ❌ 无项目导航：所有工具强制传 projectId，Agent 无法自主发现项目与角色
- ❌ 无对象类型详情/属性/链接类型读取（建模与映射的前置）
- ❌ 无建模写操作
- ❌ 动作域（Action）完全未开放——闭环终点缺失
- ❌ 无分析上下文/对象集（漏斗与批量动作的数据底座）

### 1.2 现有工具设计缺陷

| 工具 | 问题 |
| --- | --- |
| 全部 | 强制 projectId：Agent 面对自然语言请求时第一步应自主列项目定位，而非要用户先查 UUID |
| `ontology.get_working_changes` | 语义含糊（返回的是分支提交记录）；要求 branchId 但无列分支工具——**死链** |
| `run.search_objects` | `where` 为裸 object，内部 QueryExpression 算子结构（EQ/GT/IN…）未暴露，Agent 无法正确构造 |
| `run.aggregate_objects` | aggregations/groupBy/timeWindow 全是 untyped object，合法枚举值未进 schema |
| `intg.list_datasources` | 只有列表无接入链路（测试连接/探测 schema/映射） |
| `ai.list_skills` | 无法读技能正文（SkillRegistry.readBody 未暴露）——**死链** |

### 1.3 结构性问题

- 工具粒度参差；资源层级导航（项目→类型→属性→实例）不完整
- Action 域为自动化设计的安全机制（参数校验/前置条件/requestId 幂等/可回滚）未被利用

## 二、目标工具体系（8 组 39 个）

### A. 导航组（4，新增）——Agent 自主定位的起点

| 工具 | 类型 | 权限 | 说明 |
| --- | --- | --- | --- |
| `project.list` | R | 登录即可 | 用户可访问项目+角色+权限摘要，会话起点工具 |
| `project.get` | R | PROJECT_READ | 项目详情+成员列表 |
| `ontology.get_object_type` | R | ONTOLOGY_READ | 类型详情+全部属性+主键（修复建模/映射前置死链） |
| `ontology.list_link_types` | R | ONTOLOGY_READ | 链接类型（关系结构） |

### B. 本体读取组（2 修正 + 1 新增）

| 工具 | 动作 |
| --- | --- |
| `ontology.list_object_types` | 保留，加 includeProperties 可选参数 |
| `ontology.list_branches` | 新增：分支列表+状态+提交数（修复死链） |
| `ontology.list_commits` | 由 get_working_changes **改名**，语义对齐返回物 |

### C. 建模写组（10，阶段2 核心；WHONTO-101 起全部分支化）

| 工具 | 权限 | 安全设计 |
| --- | --- | --- |
| `ontology.create_object_type` | ONTOLOGY_BRANCH_WRITE | readOnlyHint=false；必填 branchId，可选内联属性（单 commit）；产出 object.create diff commit |
| `ontology.update_object_type` | ONTOLOGY_BRANCH_WRITE | 必填 branchId，产出 object.update diff commit；primaryKeyProperty 必须指向该对象 required=true 的属性 |
| `ontology.create_property` | ONTOLOGY_BRANCH_WRITE | 属性类型枚举进 schema；必填 branchId，产出 property.create diff commit |
| `ontology.create_link_type` | ONTOLOGY_BRANCH_WRITE | cardinality 枚举+端点校验；必填 branchId，产出 link.create diff commit |
| `ontology.update_property` | ONTOLOGY_BRANCH_WRITE | 部分更新；必填 branchId，产出 property.update diff commit |
| `ontology.delete_property` | ONTOLOGY_BRANCH_WRITE | destructiveHint=true；必填 branchId，产出 property.delete diff commit |
| `ontology.update_link_type` | ONTOLOGY_BRANCH_WRITE | 部分更新；必填 branchId，产出 link.update diff commit |
| `ontology.delete_link_type` | ONTOLOGY_BRANCH_WRITE | destructiveHint=true；必填 branchId，产出 link.delete diff commit |
| `ontology.delete_object_type` | ONTOLOGY_BRANCH_WRITE | destructiveHint=true；占用校验（无属性无链接）；产出 object.delete diff commit |
| `ontology.create_branch` | ONTOLOGY_BRANCH_WRITE | 基于 latest，不碰 main |

**WHONTO-101 修正**：建模写工具不再直接写 main 工作模型（旧实现绕过了分支→提交→提案→发布的版本管控）。现在每次建模写操作只在 OPEN 分支上生成一个结构化 diff commit，main 工作模型仅在人工审核发布（proposal publish → OntologyDiffApplier）时变更。

**不做**（留阶段3+HITL）：proposal/approve/publish——审批链是人审语义。

### D. 数据集成组（6）

| 工具 | 类型 | 说明 |
| --- | --- | --- |
| `intg.list_datasources` | R | 保留 |
| `intg.test_connection` | R+副作用 | 支持未保存的临时配置（Agent 试错友好） |
| `intg.discover_schema` | R | 表结构（列名/类型），映射前置 |
| `intg.list_datasets` | R | 数据集+字段 |
| `intg.get_mapping` | R | 类型↔数据集字段映射 |
| `intg.save_mapping_draft` | W (MAPPING_EDIT) | 只存草稿；apply/activate 需控制台人工确认（激活触发物化） |

### E. 数据运行组（5）

| 工具 | 修正 |
| --- | --- |
| `run.search_objects` | schema 重写：where 为结构化数组 `{property, operator(EQ/NE/GT/GTE/LT/LTE/IN/LIKE), value}`；排序 `{property, direction}` |
| `run.get_object` | 新增：单对象详情+血缘摘要 |
| `run.aggregate_objects` | schema 结构化：metrics `{type(枚举), property, operator, value}`；groupBy `{type, property, interval(枚举)}` |
| `run.create_object_set` | 新增（W）：搜索条件固化为对象集——**连接查询域与动作域的桥梁** |
| `run.resolve_object_set` | R：对象集分页解析（动作执行前预览目标） |

### F. 动作组（6，闭环终点）

| 工具 | 权限 | 说明 |
| --- | --- | --- |
| `action.list_types` | OBJECT_EXPLORE | 动作类型+参数定义+前置条件 |
| `action.get_type` | OBJECT_EXPLORE | 完整定义（参数 schema/属性规则/webhook） |
| `action.execute` | ACTION_EXECUTE | params 按 ParameterDefinition 校验；目标支持 objectIds 或 objectSetId；requestId 幂等；destructiveHint=true |
| `action.get_run` | OBJECT_EXPLORE | 执行详情（逐对象结果+副作用状态） |
| `action.revert_run` | ACTION_EXECUTE | 回滚（destructiveHint=true） |
| `action.retry_side_effect` | ACTION_EXECUTE | 重试失败 webhook |

### G. 分析组（3）

| 工具 | 说明 |
| --- | --- |
| `analysis.create_context` | ANALYTICS_READ：保存分析上下文 |
| `analysis.get_context` | 读回 |
| `analysis.get_funnel_run` | 漏斗执行结果（list/get 视实现合并） |

（Quiver 看板 CRUD 属 UI 编排，不进 MCP）

### H. AI/技能组（2）

| 工具 | 修正 |
| --- | --- |
| `ai.list_skills` | 保留 |
| `ai.read_skill` | 新增：返回技能正文（修复死链） |

## 三、闭环验证场景（自检）

1. **纯读分析**：project.list → get_object_type → search → aggregate → create_context
2. **数据接入**：test_connection(临时) → discover_schema → 对照 get_object_type → save_mapping_draft →（人工确认激活）
3. **动作执行（重点）**：project.list → get_object_type → search → create_object_set → list_types/get_type → execute(objectSetId, requestId 幂等) → get_run →（失败时）revert/retry
4. **建模**：create_branch → get_object_type → create_property（分支 commit，控制台 review 后人工提案合并）

**死链清零原则**：工具返回的任何 ID 必有工具可消费；要求的任何 ID 参数必有工具可产出。

## 四、安全设计

1. **权限天然分级**：A/B=VIEWER 起；C/D 写=EDITOR+；E=OBJECT_EXPLORE；F 执行=ACTION_EXECUTE；G=ANALYTICS_READ——与控制台一致，零新增授权面
2. **写操作三道闸**：MCP 注解（readOnlyHint/destructiveHint→客户端确认）+ 服务端权限/业务校验 + 审计全覆盖
3. **schema 即文档**：枚举/算子/结构全部进 inputSchema，Agent 无需外部文档

## 五、实施切分

### 迭代 1（约 1.5 周）：导航 + 修正 + 动作读 —— 16 个工具（低风险，1 个写）

A 组 4 + B 组修正（list_commits 改名、list_branches、get_object_type）+ E 组 schema 重写与新增（get_object/create_object_set/resolve）+ F 组读侧 3（list_types/get_type/get_run）+ ai.read_skill

### 迭代 2（约 1.5~2 周）：写操作 + 执行闭环 —— 14 个工具（写密集 + HITL）

C 组建模 5 + D 组集成 6（含 test_connection/discover_schema/save_mapping_draft）+ F 组执行侧 3（execute/revert/retry，destructiveHint）

每迭代含：e2e 测试扩展（成功/越权/schema 校验）、`docs/mcp-server.md` 更新、DSH 实测。

### 保留原任务卡的 Skills 部分

内置技能标准化 + 外部技能包（whartonto-modeling/whartonto-integration）+ SkillRegistry 升级，随迭代 2 交付。

## 六、待决策

1. `action.execute` 是否加 `dryRun` 参数（硬闸：校验+前置条件检查不落库）？当前倾向软引导（工具描述建议先 resolve_object_set 预览）
2. 漏斗工具 list/get 是否合并
