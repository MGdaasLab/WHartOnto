<div align="center">

<img src="./apps/web/public/favicon.svg" alt="WHartOnto" width="96" />

# WHartOnto 企业业务本体平台

**开源企业业务本体平台 · 让 AI 融入您的组织 · 原生支持 MCP**

[English](./README.md) | 简体中文

[![License](https://img.shields.io/badge/License-WHartOnto%20OSS%20(Apache%202.0%20%2B%20附加商业条款)-0187e2)](./LICENSE)
[![Java](https://img.shields.io/badge/Java-21-14d071)](./services/api/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-14d071)](./services/api/pom.xml)
[![React](https://img.shields.io/badge/React-19%20%2B%20TypeScript-0187e2)](./apps/web/package.json)
[![MCP](https://img.shields.io/badge/MCP-OAuth%202.1%20%2B%20PAT-00a896)](./docs/mcp-server.md)

</div>

WHartOnto 将散落在各业务系统中的实体与关联（业务语义）、校验约束与权限边界（业务规则）、状态变更操作（受控动作）统一建模为**业务本体层（Ontology）**，并通过标准 **MCP（`/mcp`）** 与 **Skills 技能包**向任意 AI Agent 开放。

无论是 **Claude Code**、**Cursor** 还是企业自建 Agent，装上配套 Skills 包并连上 `/mcp`，即可完成从业务问题发现、本体建模、数据接入映射、多跳关联分析到受控业务动作（Action）执行的完整闭环——**人与 Agent 共用同一套业务语义、规则约束、权限边界与动作审计**。

<div align="center">

<img src="./docs/images/whartonto-promo.gif" alt="WHartOnto 企业业务本体平台产品介绍动图预览" width="840" />

</div>

---

## 为什么选择 WHartOnto？

企业将 AI 推向核心业务时，常见有三类主流落地路线。围绕**业务语义、业务规则、动作执行**三个关键场景，对比它们与 WHartOnto 的差异：

| 维度与业务场景 | RAG / Text2SQL<br/>（问答与 ChatBI） | AI 工作流编排<br/>（如 Dify / Coze / n8n） | Agent 直连 API / 裸 MCP<br/>（直接封装系统接口） | WHartOnto<br/>（业务本体 + MCP） |
| --- | --- | --- | --- | --- |
| **业务语义**<br/>*例*：供应商延误交货，立刻查清波及了哪些客户订单、备货和交付计划 | RAG 只召回非结构化文档；Text2SQL 直连晦涩物理库表，缺统一对象与关联语义，跨多表极易写错 SQL。 | 按单场景零散拼接 SQL 或接口数据，缺乏全局对象关系图谱，换个追问维度就得新画一条流。 | 把几十个零散业务接口直接丢给模型，Agent 需多轮试错拼装跨系统关系，慢且容易漏查。 | 多源数据统一建模为**对象与关联**并注水检索，人机经控制台或 `/mcp` 秒级完成对象 360° 与多跳影响面排查。 |
| **业务规则**<br/>*例*：风控或结算规则调整要全局生效，且不同岗位只能看各自权限内的客户与合同 | 规则靠文档切片或 Prompt 注入，口径易漂移；常挂高权库账号查数，难落细粒度数据密级。 | 规则写死在各画布分支与节点 Prompt 里，业务一变多条流全线返工，缺版本评审与统一密级管控。 | 规则与鉴权散落在各底层接口与不同 Agent Prompt 中，难统一治理，跨系统调用易越权。 | 模型与规则走**类 Git 分支提案评审发布**，全端与 `/mcp` 实时同步；内置 OAuth 2.1、RBAC 与**数据密级**，人机共守同一边界。 |
| **动作执行**<br/>*例*：查出高风险订单后，直接冻结发货、发起审批，误操作可撤回追责 | 本质是只读问答/查数，只能给分析建议，查出问题仍需人工切回各业务系统操作。 | 流程路线必须预先画死，难适配 AI 动态处置；HTTP 节点直写缺少前置守卫、冲正回退与统一审计。 | 直接放权调底层写接口缺少统一前置守卫、重试与冲正回退，大模型一旦误触发就是不可逆脏数据。 | 写操作封装为**受控动作（Action）**，自带前置守卫、重试、**冲正回退（Revert）**与不可篡改审计，让 AI 在护栏内安全闭环。 |

---

## 核心能力

- **类 Git 本体控制面**：可视化画布建模（对象类型、属性、主键、链接关系、校验规则），支持分支（Branch）、提交（Commit）、差异提案（Proposal Diff）、评审门禁与发布。
- **数据集成与 Funnel 注水引擎**：支持关系型数据源（内置 PostgreSQL、SQL Server 驱动，支持外部挂载 MySQL / Oracle 驱动）探测表结构、建立直接本体映射，并执行全量快照或增量（`UPSERT_DELTA`）Funnel 注水写入 OpenSearch。
- **对象探索器与分析卡片**：支持全文检索与多维过滤、保存动态/静态对象集（Object Sets）、对象 360 度详情与多跳关系图谱遍历，以及分组拆解与趋势分析卡片。
- **受控业务动作（Action）引擎**：定义参数化动作类型、状态前置守卫（Preconditions）与副作用，支持在线执行、重试、冲正回退（Revert）及全链路审计事件追踪。
- **原生 `/mcp` 服务端与内置 OAuth 2.1 授权服务器**：同进程开放 48 个结构化 MCP 工具，内置 Spring Authorization Server（支持 RFC 8414 / RFC 9728 自动发现、授权码 + PKCE、客户端凭证）与 `whonto_` 个人访问令牌（PAT）双轨鉴权，无需强依赖外部 IdP 即可开箱接入 MCP 客户端。
- **配套 Agent 领域技能包（`skills/`）**：提供 7 个开箱即用技能（路由导航、FDE 问题发现、本体建模、动作设计、数据接入、查询分析、动作运营），教会 Agent 标准工程方法论。
- **企业级安全治理**：`LOCAL` 认证策略（Argon2id 本地凭据 + 可选 LDAP 企业目录绑定）、Redis 不透明会话 + HttpOnly Cookie + CSRF 防护、系统与项目两级 RBAC、数据密级标记（Markings）与细粒度数据权限控制。

---

## 5 分钟快速上手

### 方式一：Docker 一键启动（推荐体验，无需本地 JDK / Maven / Node）

```bash
git clone https://github.com/mgdaaslab/whartonto.git
cd whartonto
docker compose -f infra/quickstart.yml up -d --build
```

API 与 Web 镜像在容器内从源码构建，一条命令拉起 PostgreSQL、Redis、API（`:8080`，含 `/mcp`）与控制台（`:5173`）。首次启动自动完成 Flyway 迁移与种子本体，并由 `bootstrap-credentials` 任务为开发账号写入 `admin / admin`、`analyst / analyst`（仅当口令为空时，首次登录后自动升级为 Argon2id）。浏览器访问 `http://localhost:5173`。

> **仅限本机体验**：LOCAL 认证、明文 HTTP、开发用主密钥。生产部署请使用 Helm Chart（`infra/helm/whartonto`）。国内网络可 `export IMAGE_REGISTRY_PREFIX=docker.m.daocloud.io/ USE_MAVEN_MIRROR=true` 加速；已有镜像时用 `WHARTONTO_IMAGE_PREFIX` / `WHARTONTO_IMAGE_TAG` 免构建。若 Docker Desktop 配置了代理导致构建中断，重跑同一命令即可。

### 方式二：从源码启动（开发）

#### 环境要求

- **Docker** 与 **Docker Compose**
- **JDK 21** 与 **Maven 3.9+**（源码启动后端）
- **Node.js 22+** 与 **npm**（源码启动前端）

### 1. 克隆仓库

```bash
git clone https://github.com/mgdaaslab/whartonto.git
cd whartonto
cp .env.example .env
```

> 国内网络若拉取 Docker Hub 官方镜像较慢，可在 `.env` 中配置 `IMAGE_REGISTRY_PREFIX`（详见 [容器镜像源配置指南](./docs/docker-registry-mirrors.md)）。

### 2. 启动基础依赖容器

```bash
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

### 3. 启动后端 API

```bash
cd services/api
mvn spring-boot:run
```

- 健康检查：`http://localhost:8080/actuator/health`
- Swagger UI：`http://localhost:8080/swagger-ui.html`

### 4. 启动前端控制台

```bash
cd apps/web
npm ci
npm run dev
```

浏览器访问 `http://localhost:5173`。本地开发模式（`LOCAL` 认证策略）使用开发体验账号 `admin` / `admin` 与 `analyst` / `analyst`（**任何非本地环境部署前请务必修改默认密码**）。

> **全新数据库注意**：Flyway 迁移只创建账号、不写入口令（`local_credential.password_hash` 为空，登录会返回 `AUTH_INVALID_CREDENTIALS`）。若你的本地库是刚初始化的，先执行一次与 quickstart 相同的引导，或通过管理员在控制台重置：
>
> ```sql
> UPDATE local_credential lc
> SET password_hash = CASE ui.login_name WHEN 'admin' THEN '{noop}admin' WHEN 'analyst' THEN '{noop}analyst' END,
>     password_algorithm = 'NOOP_LEGACY', force_change = false, updated_at = CURRENT_TIMESTAMP
> FROM user_identity ui
> WHERE ui.id = lc.user_identity_id AND ui.identity_type = 'LOCAL'
>   AND ui.login_name IN ('admin', 'analyst') AND (lc.password_hash IS NULL OR lc.password_hash = '');
> ```

### 5. 将你的 AI Agent 接入 WHartOnto

1. **安装 Skills 技能包**（以 Claude Code 为例）：
   ```bash
   cp -r skills/{using-whartonto,fde-problem-to-model,whartonto-domain-modeling,whartonto-action-design,whartonto-data-access,whartonto-data-analysis,whartonto-action-ops} ~/.claude/skills/
   ```
2. **连接 `/mcp` 服务端**：
   - **方式 A：PAT 个人访问令牌（最简接入）** —— 登录控制台进入「个人资料 → 个人访问令牌」创建含 `mcp` 权限的 `whonto_` 令牌，写入客户端 MCP 配置：
     ```json
     {
       "mcpServers": {
         "whartonto": {
           "type": "http",
           "url": "http://localhost:8080/mcp",
           "headers": {
             "Authorization": "Bearer whonto_your_token_here"
           }
         }
       }
     }
     ```
   - **方式 B：OAuth 2.1（授权码 + PKCE）** —— 支持 RFC 9728 标准发现的 MCP 客户端可直接指向 `http://localhost:8080/mcp`，自动拉起浏览器完成登录与授权同意（详见 [MCP OAuth 指南](./docs/mcp-oauth.md)）。

---

## 文档导航

- **Agent 与 MCP 集成手册**
  - [MCP 服务端说明](./docs/mcp-server.md)
  - [MCP OAuth 2.1 与应用注册](./docs/mcp-oauth.md)
  - [MCP 工具参考手册（v2）](./docs/mcp-tools-v2.md)
  - [WHartOnto Agent Skills 说明](./skills/README.md)
- **部署、接数与安全运维手册**
  - [Kubernetes & Helm 部署指南](./docs/k8s-deployment.md)（[Helm Chart 参数说明](./infra/helm/whartonto/README.md)）
  - [外部 JDBC 驱动挂载说明（MySQL / Oracle）](./infra/drivers/README.md)
  - [容器镜像加速源配置](./docs/docker-registry-mirrors.md)
- **源码开发与社区贡献**
  - [开发者与贡献指南（CONTRIBUTING.md）](./CONTRIBUTING.md)
  - [安全漏洞上报策略（SECURITY.md）](./SECURITY.md)

---

## 开源许可与商业授权

WHartOnto 主仓库采用 **[WHartOnto 开源许可协议](./LICENSE)**（中英双语，基于 **Apache License 2.0** 并附带附加商业条款）：

1. **规模门槛内免费使用**：个人使用及非商业研究（学术研究、基准测试、评测与教学）不受规模限制；企业或组织在自身及关联方合并口径下，只要**累计融资总额**与**年度总收入**均不超过 **1,000,000 美元**，即可免费内部使用或向第三方提供产品与服务。
2. **超出规模门槛需商业许可**：如合并口径下的累计融资总额或年度总收入任一项超过 **1,000,000 美元**，无论内部使用或向第三方提供服务，均须事先向**山东麦港数据系统有限公司**取得书面商业许可。
3. **标识义务**：未另行取得商业许可而向第三方提供产品或服务时，须显著展示“Powered by WHartOnto”并链接至 `https://github.com/mgdaaslab/whartonto`。

配套技能包（`skills/`）采用标准 **Apache License 2.0** 宽松协议开放。第三方依赖与外部数据库驱动声明详见 [NOTICE](./NOTICE) 与 [THIRD-PARTY-LICENSES.md](./THIRD-PARTY-LICENSES.md)。

如需咨询商业许可或 **专业版（Pro Edition）**，欢迎通过 GitHub Discussions 或官方渠道联系**山东麦港数据系统有限公司**维护团队。

<sub>本仓库提及的所有第三方产品名称、标识与商标均归各自权利人所有，仅用于技术对比与生态互操作说明。</sub>
