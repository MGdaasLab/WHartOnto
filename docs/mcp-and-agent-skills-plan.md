# WHartOnto 能力开放方案：MCP Server + Agent Skills

> 版本：v1.0（2026-09-22）
> 状态：方案评审稿
> 范围：将 WHartOnto 平台能力（本体建模、数据集成、对象查询等）通过 MCP (Model Context Protocol) 与 Agent Skills 两种机制开放给外部 Agent 调用。

---

## 1. 背景与调研结论

### 1.1 MCP（Model Context Protocol）

MCP 是 Anthropic 发起的开放协议，现已成为行业事实标准，用于 AI 应用与外部工具/数据源之间的标准化连接。基于本次网络调研（2026-09 快照）：

**规范版本演进**（来源：[modelcontextprotocol.io](https://modelcontextprotocol.io/specification/2025-11-25/changelog)）：

| 版本 | 时间 | 关键内容 |
| --- | --- | --- |
| 2024-11-05 | 初版 | stdio 传输、Tools/Resources/Prompts 原语 |
| 2025-03-26 | 修订 | HTTP+SSE 传输、OAuth 2.1 授权框架 |
| 2025-06-18 | 修订 | **Streamable HTTP** 取代 HTTP+SSE、授权强化、 elicitation |
| 2025-11-25 | 修订 | OIDC 发现、工具图标、工具命名指引（SEP-986）、Task 长任务、JSON Schema 2020-12 默认方言 |
| 2026-07-28 | 最新 | 持续演进（spec latest 页面） |

**核心要点**：

1. **三大原语**：Tools（模型可调用）、Resources（模型可读取）、Prompts（预置提示模板）。加上 Sampling/Elicitation 作为服务器反向能力。
2. **传输**：推荐 **Streamable HTTP**（`/mcp` 端点，单端点 POST+GET SSE），支持无状态模式；stdio 用于本地进程场景。
2'. **授权**：基于 OAuth 2.1，支持 OIDC Discovery、Protected Resource Metadata（RFC 9728）、Client ID Metadata Documents（动态注册）。
3. **工具命名**（SEP-986，2025-11-25 新增）：1–128 字符，仅 `[A-Za-z0-9_.-]`，大小写敏感，服务器内唯一。
4. **长任务**：2025-11-25 实验性引入 **Tasks**（`taskSupport` 协商），支持轮询与延迟结果获取——契合 WHartOnto 的管道执行、proposal merge 等长耗时操作。
5. **生态**：Claude/Cursor/Codex 等主流 Agent 客户端均原生支持；Java 生态有官方 SDK。

**Java 实现选型**（来源：[Spring AI MCP 文档](https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html)、[MCP Java SDK](https://github.com/modelcontextprotocol/java-sdk)）：

- 官方 Java SDK（`io.modelcontextprotocol.sdk:mcp`）v2.0.1：三层架构（Client/Server - Session - Transport），支持 stdio / Streamable HTTP / 无状态模式。
- **Spring AI 2.0** 提供注解式 MCP Server：`@McpTool` / `@McpResource` / `@McpPrompt` 注解 + Boot Starter 自动装配，自动生成 JSON Schema，且已迁移 Spring 传输层实现到 `org.springframework.ai` 组下。
- Spring AI 2.0 要求 MCP Java SDK ≥ 1.0.0（当前 2.0.1），Java 17+（项目 Java 21 ✅）。
- 注意：Spring AI 2.0 要求 Spring Boot ≥ 3.5（项目当前 3.3.7，需评估升级或用 SDK 裸用）。

### 1.2 Agent Skills

Agent Skills 于 2025-10 发布、**2025-12-18 成为跨平台开放标准**（[agentskills.io](https://agentskills.io/)），Claude/Cursor/Codex/OPPO 等已支持。

**核心格式**：一个目录 + `SKILL.md`（YAML frontmatter + Markdown 正文）：

```
skill-name/
├── SKILL.md          # 必需：name/description 元数据 + 指令
├── scripts/          # 可选：可执行脚本
├── references/       # 可选：参考文档
└── assets/           # 可选：模板/资源
```

**三级渐进式披露**（Progressive Disclosure）是核心设计：

1. 元数据级（~100 tokens）：启动时仅加载 name + description 进系统提示。
2. 指令级（<5000 tokens 建议）：任务相关时才读取 SKILL.md 全文。
3. 资源级（按需）：scripts/references/assets 只在需要时加载。

**SKILL.md frontmatter 字段**（开放标准）：`name`（≤64 字符，小写-连字符）、`description`（≤1024 字符，说明"做什么+何时用"）、`license`、`compatibility`（≤500 字符）、`metadata`（自由 KV）、`allowed-tools`（实验性）。

**与 MCP 的关系**（Anthropic 官方定位）：**互补而非替代**——Skills 教 Agent "怎么把工具组合起来完成复杂工作流"（程序性知识），MCP 给 Agent "手"（工具调用）。Skills 可引用 MCP 工具（通过 `allowed-tools` 或正文指示），共同构成完整能力。

### 1.3 竞品/邻域参考

- 业界主流企业本体平台均在演进 "Ontology as MCP Server" 路线（将 Object Query / Type System 开放给 Agent），方向一致，WHartOnto 顺应行业趋势。
- 内部参考：项目 `ai/harness` 已有简化 Skill 机制（`SkillRegistry` 扫描 `classpath*:skills/*/SKILL.md`），格式与开放标准同构（frontmatter name/description），可直接演进对齐。

---

## 2. 现状盘点：可开放的能力清单

基于对代码库的盘点（`services/api` 各域 Controller 与内部 AI 工具层）：

| 域 | 能力 | 代表端点/类 | 适合开放的接口（MCP Tools 候选） |
| --- | --- | --- | --- |
| ontology | 本体建模（对象类型/属性/链接类型/分支/提案） | `OntologyController` | 列出对象类型、读取 working changes、创建/修改类型、创建提案 |
| ontology | 本体发布版本 | OntologyVersion | 读取已发布版本、版本 diff |
| integration | 数据源管理与 schema 探测 | `DataSourceController` | 测试连接、列出 schema、注册数据源 |
| integration | 数据集与字段映射 | `DatasetController` / `OntologyMappingController` | 列出数据集、创建映射、校验映射 |
| integration | 管道注册与输出 schema | `PipelineController` | 注册管道、查询管道状态 |
| integration | 数据血缘 | `LineageController` | 查询血缘图 |
| runtime | 对象查询（实例数据） | `ObjectQueryController` / `ObjectSetController` | 对象搜索/过滤/聚合 |
| runtime | 数据集物化/水合 | `MappingHydrationController` / `DatasetVersionController` | 触发水合、查询版本 |
| analysis | 分析上下文与聚合 | `AnalysisContextController` / `ObjectAggregationController` | 聚合分析 |
| analysis | 漏斗分析 | `FunnelRunController` | 执行漏斗 |
| ai | AI 建模对话（vibe modeling） | `VibeModelingController` | 触发 AI 建模、查询会话 |
| ai/harness | 内部 Agent 运行 | `AgentRunController` / `SkillCatalogController` | 列出技能、启动/查询 agent run |

**关键洞察**：内部 `ai/agent/tool/*Tools.java`（ObjectTypeTools/PropertyTools/LinkTypeTools/LayoutTools/ContextQueryTools）与 `ai/harness/tool/ModelingHarnessTools` 已经把"建模操作"封装成内部工具（供 VibeModeling agent 调用）。这些是 MCP Tools 的**天然素材**——内部工具层与 MCP Server 工具层可共享同一套 service 调用，实现"一次封装、两处消费"。

---

## 3. 总体架构

```mermaid
flowchart LR
    subgraph External Agents
        CA[Claude / Cursor / 自研 Agent]
        CB[其他 MCP 客户端]
    end

    subgraph WHartOnto API 服务 (Spring Boot)
        direction TB
        MCPS["MCP Server 模块<br/>(Spring AI 2.0 @McpTool)"]
        SKR["SkillRegistry<br/>(对齐 agentskills.io 标准)"]
        TOOLS["内部工具层<br/>ObjectTypeTools 等"]
        SVC[领域 Service 层]
        DB[(PostgreSQL)]

        MCPS -->|复用| TOOLS
        MCPS -->|直调| SVC
        TOOLS --> SVC
        SVC --> DB
        SKR -.->|供 agent run 注入| TOOLS
    end

    CA -- "Streamable HTTP /mcp<br/>+ OAuth 2.1 (JWT)" --> MCPS
    CB -- "同左" --> MCPS
    CA -. "安装 Skill 包<br/>(SKILL.md + scripts)" .-> CA
```

要点：

1. **MCP Server 与现有 API 同进程部署**（`services/api`），共享 Service 层、安全上下文与事务——不引入独立网关，降低运维成本。
2. 工具实现**复用内部工具层**：`@McpTool` 方法体直接调用 `ObjectTypeTools` / `PropertyTools` / 各域 Service，避免两套逻辑漂移。
3. Skill 体系对齐开放标准，内置 skills 迁移到标准目录格式，同时可通过 MCP Resource 暴露给外部 Agent 发现。
4. 授权复用现有 JWT 体系：MCP 端点走内置 OAuth 2.1 授权服务器 + Resource Server 校验（详见 docs/mcp-oauth.md）。

---

## 4. 分层设计

### 4.1 MCP Server 设计

**部署形态**：同进程（`services/api` 内新增 `com.mgdaas.whartonto.mcp` 域），Streamable HTTP 传输，端点 `/mcp`（独立于 `/api/v1`）。

**依赖与版本**：`spring-ai-starter-mcp-server-webmvc`（Spring AI 2.0.x，需 Spring Boot 3.5+）——**或**保守方案：直接用官方 `io.modelcontextprotocol.sdk:mcp` + Servlet 传输，不依赖 Spring AI（避免 Boot 升级）。推荐前者（注解体验、自动 schema、生态一致性），但需先完成 Boot 3.3.7 → 3.5+ 升级评估。

**工具清单（首批，P0）**：按域分组、动词开头、领域前缀命名（符合 SEP-986）：

| MCP 工具名 | 能力 | 风险等级 | 对应内部实现 |
| --- | --- | --- | --- via `OntologyController` → service |
| `ontology.list_object_types` | 列出项目对象类型 | 只读 | OntologyService |
| `ontology.get_working_changes` | 读取分支工作区变更 | 只读 | OntologyService |
| `run.search_objects` | 对象实例搜索/过滤 | 只读 | ObjectQueryController |
| `run.aggregate_objects` | 对象聚合统计 | 只读 | ObjectAggregationService |
| `ontology.create_object_type` | 创建对象类型（OPEN 分支） | 写操作 | ObjectTypeTools |
| `ontology.update_object_type` | 更新对象类型 | 写操作 | ObjectTypeTools |
| `intg.list_datasources` | 列出数据源 | 只读 | DataSourceService |
| `intg.test_connection` | 测试数据源连接 | 只读+副作用 | DataSourceService |
| `intg.discover_schema` | 探测数据源 schema | 只读 | DataSourceService |
| `intg.list_datasets` | 列出数据集 | 只读 | DatasetService |
| `ai.run_modeling` | 触发 AI 建模（长任务→MCP Tasks） | 写+长任务 | VibeModelingService |
| `ai.list_skills` | 列出技能目录 | 只读 | SkillRegistry |

命名遵循 SEP-068 风格 `domain.action`，全小写，仅 `[a-z0-9_.-]`。

**长任务**：管道水合、proposal merge、AI 建模 run 等耗时操作，采用 2025-11-25 的 Tasks 机制（`execution.taskSupport`），返回 task handle 供轮询——与现有 `AgentRunService` 事件流模型天然契合。

**错误处理对齐规范**：输入校验/业务错误 → Tool Execution Error（`isError:true` + 可自纠错文案，复用 AppException 翻译）；协议错误 → JSON-RPC error。让外部 Agent 能自纠错重试。

**授权**：复用 Keycloak/OIDC。MCP 端点配置 Spring Security OAuth2 Resource Server，scope 设计（如 `ontology:read` / `ontology:write` / `integration:read` / `ai:run`），工具级校验复用 `ProjectAuthorizationService` 两级权限模型。**发布 `.well-known/oauth-protected-resource`** 指向 Keycloak（RFC 9728）。

**限流与审计**：工具调用走 audit 域记录（who/what/when/args digest），读写工具分开限流阈值。

### 4.2 Agent Skills 设计

**双轨产出 Skill**：

1. **内置技能（平台维护）**：现有 `services/api/src/main/resources/skills/` 下的 `ontology-modeling` / `ontology-analysis` 迁移到标准格式（补 `metadata.version`、`compatibility`、目录化 references/）。
2. **面向外部 Agent 的技能包（交付物）**：打包发布到 `skills/` 仓库根目录（repo root），每个技能一个目录，可直接被 Claude Code / Cursor 安装。首批：

```
skills/
├── whartonto-modeling/
│   ├── SKILL.md          # 如何用 MCP 工具完成一次"读模型→提出方案→产出 diff"的建模流程
│   ├── references/
│   │   ├── ONTOLOGY-CONCEPTS.md    # 本体/分支/提案/发布 概念速查
│   │   └── ONTOLOGY-DIFF.md        # OntologyDiffChange 结构参考
│   ├── scripts/
│   │   └── check_run_status.py     # 轮询 agent run 状态脚本
│   └── assets/
│       └── diff-template.json      # diff 骨架模板
└── whartonto-integration/
    ├── SKILL.md          # 数据源接入→数据集→映射→管道 数据集成工作流
    └── references/
        └── MAPPING-RULES.md        # 字段映射规则与校验说明
```

**SKILL.md 示例（whartonto-modeling）**：

```yaml
---
name: whartonto-modeling
description: >-
  使用 WHartOnto MCP 工具完成本体建模任务：读取当前模型、在 OPEN 分支设计对象类型/属性/链接类型修改、
  产出符合 OntologyDiffChange 结构的变更。适用于"帮我建个客户本体""分析现有模型"等请求。
  Use when the user asks to model ontologies, design object types, or modify the WHartOnto ontology.
compatibility: Requires WHartOnto MCP server (whartonto.mcp) with ontology:write scope
metadata:
  author: mgdaas
  version: "1.0"
allowed-tools: mcp__whartonto__ontology_list_object_types mcp__whartonto__ontology_create_object_type
---

# WHartOnto 本体建模工作流

## 步骤
1. 先调用 `ontology.list_object_types` 读取当前模型全貌...
2. 冲突处理：命名冲突时换名重试，不要重复报错...
3. 产出 diff 结构（见 references/ONTOLOGY-DIFF.md）...
4. 不主动 commit/提案/发布，向用户确认后操作...
```

**分发方式**：
- 仓库内 `skills/` 目录（git 分发，Claude Code 直接 `~/.claude/skills` 软链或 marketplace 安装）。
- 可选：通过 MCP Resources 暴露 `whartonto://skills/{name}` 供 Agent 按需拉取（与 SkillRegistry 互补）。

### 4.3 内部 SkillRegistry 对齐开放标准（技术债清理）

现有 `SkillRegistry` 手写 frontmatter 解析仅支持单行 name/description，需升级：

1. 解析支持完整字段（metadata/compatibility/license），多行 description（`>-` 折叠块）。
2. 目录约定对齐：支持 `references/` `scripts/` 子目录，SKILL.md 相对路径引用。
3. `SkillDescriptor` 扩展字段（version、compatibility）。
4. 可选：引入 `skills-ref validate` 到 CI（校验内置技能格式合法性）。

---

## 5. 安全设计

| 层面 | 措施 |
| --- | --- |
| 传输 | HTTPS + Streamable HTTP；本地调试可用 stdio profile |
| 授权 | OAuth 2.1 via Keycloak；`/mcp` 走 Resource Server；工具级 scope（read/write 分离） |
| 项目级权限 | 复用 PROJECT_ADMIN/ONTOLOGY_EDITOR/ANALYST/VIEWER → ProjectPermission 映射，MCP 工具按 projectId 参数路由校验 |
| 审计 | 每次工具调用记录 audit（principal、tool、args 摘要、耗时、结果码） |
| 限流 | 按工具风险等级（只读/写/长任务）差异化限流，复用现有 rate limit 设施 |
| 工具注解 | 利用 MCP annotations（readOnlyHint/destructiveHint/openWorldHint）明示风险 |
| Skill 安全 | 只从可信源安装；技能包入库前人工审计（对应 Anthropic 安全建议） |
| 输出脱敏 | 数据源密码等敏感字段在工具输出中脱敏（DataSource 工具只返回 masked 信息） |

---

## 6. 实施路线图

**阶段 0（1 天）决策项**：
- Spring Boot 3.3.7 → 3.5+ 升级评估（Spring AI 2.0 前置），或选择 SDK 裸用方案。

**阶段 1（MVP，约 1-2 周）**：
1. 引入 MCP Server 依赖，`/mcp` 端点 + OAuth Resource Server 保护。
2. 首批 6 个只读工具（list/get/search/aggregate 类）：`ontology.list_object_types`、`ontology.get_working_changes`、`run.search_objects`、`run.aggregate_objects`、`intg.list_datasources`、`ai.list_skills`。
3. Streamable HTTP + 无状态模式；audit 接入。
4. 端到端验证：Claude Code / Cursor 连接实测。

**阶段 2（写操作 + Skills，约 2-3 周）**：
1. 写工具：`ontology.create/update_object_type` 等（复用 ObjectTypeTools 等内部工具层）。
2. 依赖升级完成（若走 Spring AI 路线）。
3. 内置 skills 标准化改造 + 外部技能包 `skills/` 首批 2 个（modeling/integration）。
4. SkillRegistry 解析器升级（完整 frontmatter + 子目录支持）。

**阶段 3（长任务与深化，约 2-4 周）** ：
1. MCP Tasks 接入：`ai.run_modeling`、管道水合、merge proposal 等长任务工具化。
2. MCP Resources 暴露技能目录与本体 schema（`whartonto://projects/{id}/ontology`）。
3. MCP Prompts：预置"建模向导""血缘分析"等模板。
4. 写操作确认 UX：外部客户端 HITL（human-in-the-loop）确认流。
5. skills-ref validate 进 CI。

**验收标准**：
- Claude Code 配置 WHartOnto MCP server 后，能完成"列出项目对象类型→描述某类型属性→搜索实例"闭环。
- Cursor 同样连通。
- 安装 `whartonto-modeling` skill 后，Claude 能按技能指引完成一次建模任务（产出合法 diff）。
- 全部工具调用有 audit 记录，权限拒绝路径有测试覆盖。

---

## 7. 队伍与职责建议

| 角色 | 职责 |
| --- | --- |
| 后端 A | MCP Server 模块、工具封装、安全 |
| 后端 B | SkillRegistry 升级、skills 内容、audit/限流 |
| 全栈 | 控制台"能力开放"管理页（工具开关、调用统计展示，可选） |
| 产品 | 工具描述文案打磨（description 质量直接影响 Agent 调用准确率） |

---

## 8. 开放问题（需评审决策）

1. **Spring Boot 升级风险**：3.3.7→3.5+ 是否与现有依赖（MyBatis、agentscope、Testcontainers）冲突？需 PoC 验证。（保守替代：官方 Java SDK 裸用，Servlet 传输）
2. **外部 Agent 的身份**：外部 Agent 代表用户还是服务账号？项目级权限如何映射（建议支持 service account + 项目角色绑定）。
3. **Skills 分发的边界**：技能包是否含平台专有概念文档？对外发布策略（内网 git / 公开 marketplace）？
4. **MCP Registry**：是否接入公共 MCP Registry（2025-06-18 引入）做服务发现？内网部署可暂缓。
5. **版本策略**：工具 schema 变更如何通知客户端（`tools/list_changed` 通知 + 语义化版本 metadata）。

---

## 参考来源

- MCP 规范 2025-11-25 changelog：https://modelcontextprotocol.io/specification/2025-11-25/changelog
- MCP Tools 规范（命名、Tasks、错误处理）：https://modelcontextprotocol.io/specification/2025-11-25/server/tools
- Spring AI MCP 集成：https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html
- MCP Java SDK：https://github.com/modelcontextprotocol/java-sdk
- Agent Skills 开放标准：https://agentskills.io/specification
- Anthropic Agent Skills 工程博客：https://www.anthropic.com/engineering/equipping-agents-for-the-real-world-with-agent-skills
