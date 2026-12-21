<div align="center">

<img src="./apps/web/public/favicon.svg" alt="WHartOnto" width="96" />

# WHartOnto

**Open-Source Enterprise Business Ontology Platform · Integrate AI into Your Organization · Native to MCP**

English | [简体中文](./README_CN.md)

[![License](https://img.shields.io/badge/License-WHartOnto%20OSS%20(Apache%202.0%20%2B%20Additional%20Terms)-0187e2)](./LICENSE)
[![Java](https://img.shields.io/badge/Java-21-14d071)](./services/api/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3-14d071)](./services/api/pom.xml)
[![React](https://img.shields.io/badge/React-19%20%2B%20TypeScript-0187e2)](./apps/web/package.json)
[![MCP](https://img.shields.io/badge/MCP-OAuth%202.1%20%2B%20PAT-00a896)](./docs/mcp-server.md)

</div>

WHartOnto models your enterprise entities and relationships (business semantics), validation constraints and access boundaries (business rules), and state-changing operations (governed actions) into a unified **Ontology Layer**, and exposes them safely to any AI Agent via the **Model Context Protocol (`/mcp`)** and **Agent Skills**.

Connect **Claude Code**, **Cursor**, or your in-house Agents to `/mcp`, install the companion Skills pack, and go from problem discovery, domain modeling, and data hydration to multi-hop impact analysis and governed action execution—where **humans and AI Agents share the exact same business semantics, rules, permission boundaries, and action audit trail**.

<div align="center">

<img src="./docs/images/whartonto-promo.gif" alt="WHartOnto Product Overview Animated Preview" width="840" />

</div>

---

## Why WHartOnto?

When bringing AI into core enterprise operations, teams typically try one of three approaches. Here is how they compare with WHartOnto across **business semantics**, **business rules**, and **action execution**:

| Dimension & Business Scenario | RAG / Text2SQL<br/>(Q&A & ChatBI) | AI Workflow Builders<br/>(e.g. Dify / n8n) | Agent + Direct APIs / Raw MCP<br/>(Wrapped Endpoints) | WHartOnto<br/>(Business Ontology + MCP) |
| --- | --- | --- | --- | --- |
| **Business Semantics**<br/>*e.g.* A supplier delays shipment—immediately trace every affected customer order, inventory allocation, and delivery plan | RAG retrieves unstructured text chunks; Text2SQL queries cryptic physical schemas without shared object/link semantics, easily hallucinating multi-table SQL. | Stitches SQL or API payloads per workflow with no shared enterprise object graph; every new question means building another flow. | Dumps dozens of raw ERP/WMS endpoints onto the LLM; Agents burn turns stitching cross-system links by trial and error and still miss impact. | Models multi-source data into unified **Objects & Links** hydrated for search; humans and Agents run 360° lookup and multi-hop impact tracing via `/mcp`. |
| **Business Rules**<br/>*e.g.* Risk or billing rules change globally, while each role can only view customers and contracts within its clearance | Rules rely on retrieved snippets or prompts that drift easily; shared high-privilege DB accounts bypass row-level security and data markings. | Rules are duplicated across canvas branches and node prompts—one change breaks many flows with no review trail or unified clearance boundary. | Validation and auth stay fragmented across backend endpoints and per-Agent prompts—hard to govern and prone to privilege creep. | Evolves models and rules via **Git-like branches, diff proposals, and review gates**, syncing UI and `/mcp` on publish; built-in OAuth 2.1, RBAC, and **Data Markings** enforce one security boundary. |
| **Action Execution**<br/>*e.g.* Spot a high-risk order, immediately freeze fulfillment or trigger approval, and revert with full accountability if mistaken | Read-only by nature—stops at advice while humans still switch across apps to take action. | Execution paths must be hard-wired upfront; raw HTTP write nodes lack unified preconditions, rollback, and end-to-end auditing. | Exposing raw write APIs lacks unified preconditions, retry, and revert—one LLM mistake causes irreversible data corruption. | Encapsulates writes as governed **Actions** with preconditions, inline retry, **revert/compensation**, and immutable audit logs—letting Agents close the loop safely inside guardrails. |

---

## Key Capabilities

- **Git-Like Ontology Control Plane**: Model Object Types, Properties, Primary Keys, and Link Types on an interactive canvas with branches, commits, diff proposals, review gates, and publishing.
- **Data Integration & Funnel Hydration**: Connect relational databases (PostgreSQL, SQL Server, and user-supplied MySQL/Oracle JDBC drivers), discover schemas, map datasets directly to ontology object & link types, and run snapshot or incremental (`UPSERT_DELTA`) Funnel hydration into OpenSearch.
- **Object Explorer & Analytical Cards**: Search and filter hydrated objects, save dynamic or static Object Sets, explore 360-degree multi-hop relation graphs, and build breakdown/trend cards.
- **Governed Action Engine**: Define parameterized Action Types with preconditions, state transitions, side-effect execution, inline retry/revert workflows, and immutable audit logs.
- **Standards-Native MCP Server & Built-in OAuth 2.1**: Exposes 48 structured MCP tools in-process with a built-in Spring Authorization Server supporting RFC 8414 & RFC 9728 metadata discovery, Authorization Code + PKCE, Client Credentials, and `whonto_` Personal Access Tokens (PATs)—no external IdP required.
- **Companion Agent Skills (`skills/`)**: 7 structured domain skills (`using-whartonto`, `fde-problem-to-model`, `whartonto-domain-modeling`, `whartonto-action-design`, `whartonto-data-access`, `whartonto-data-analysis`, `whartonto-action-ops`) that teach Agents *how* to model, wire, analyze, and operate safely.
- **Enterprise-Ready Security**: `LOCAL` authentication (Argon2id local credentials + optional LDAP directory binding), Redis-backed opaque HttpOnly cookie sessions (`WHARTONTO_SESSION`) with CSRF protection, project-scoped RBAC, and fine-grained data markings/permissions.

---

## Architecture

```mermaid
flowchart TB
  subgraph Clients["Humans & AI Agents"]
    Web["Web Console (React + Vite)"]
    Agents["Claude Code / Cursor / Custom Agents<br/>+ WHartOnto Skills"]
  end

  Web -->|HTTPS Cookie + CSRF| API["WHartOnto Control Plane API<br/>(Spring Boot 3 / Java 21)"]
  Agents -->|Streamable HTTP /mcp<br/>OAuth 2.1 PKCE or PAT| API

  subgraph Core["Core Domains"]
    Ontology["Ontology Control Plane<br/>(Branches, Proposals, Schema)"]
    Runtime["Funnel Hydration & Object Query"]
    Action["Governed Action Engine & Audit"]
    Auth["Identity (LOCAL / LDAP), RBAC, Markings & OAuth 2.1 AS"]
  end

  API --> Ontology
  API --> Runtime
  API --> Action
  API --> Auth

  Ontology --> PG[("PostgreSQL 16<br/>Metadata & Object Store")]
  Runtime --> PG
  Runtime --> OS[("OpenSearch 2.15<br/>Search & Aggregations")]
  Auth --> Redis[("Redis 7<br/>Opaque Sessions & Cache")]
```

---

## Quickstart

### Option 1: One-command Docker (recommended for a first look — no local JDK / Maven / Node)

```bash
git clone https://github.com/mgdaaslab/whartonto.git
cd whartonto
docker compose -f infra/quickstart.yml up -d --build
```

The API and Web images are built from source inside the containers; a single command brings up PostgreSQL, Redis, the API (`:8080`, including `/mcp`) and the console (`:5173`). The first start runs every Flyway migration and the seed ontology, and a `bootstrap-credentials` job writes `admin / admin` and `analyst / analyst` for the dev accounts (only when empty; the API upgrades them to Argon2id on first login). Open `http://localhost:5173`.

> **Local sandbox only**: LOCAL auth, plain HTTP and a development master key. For production use the Helm chart (`infra/helm/whartonto`). In China-mainland networks, `export IMAGE_REGISTRY_PREFIX=docker.m.daocloud.io/ USE_MAVEN_MIRROR=true` speeds things up; with pre-built images set `WHARTONTO_IMAGE_PREFIX` / `WHARTONTO_IMAGE_TAG` to skip the build. If a Docker Desktop proxy interrupts the build, re-run the same command.

### Option 2: Run from source (development)

### Prerequisites

- **Docker** & **Docker Compose**
- **JDK 21** & **Maven 3.9+** (for running the API from source)
- **Node.js 22+** & **npm** (for running the Web Console from source)

### 1. Clone the Repository

```bash
git clone https://github.com/mgdaaslab/whartonto.git
cd whartonto
cp .env.example .env
```

> Deploying behind a slow Docker Hub connection? Set `IMAGE_REGISTRY_PREFIX` in `.env` (see [Container Image Mirrors Guide](./docs/docker-registry-mirrors.md)).

### 2. Start Backing Services

```bash
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

To also build and run the containerized API (`whartonto-api`) via Docker Compose:

```bash
docker compose -f infra/docker-compose.yml --profile api up -d --build
```

Or run `./scripts/run-local.sh` in Git Bash / Linux / macOS.

### 3. Start the Backend API

```bash
cd services/api
mvn spring-boot:run
```

- Health check: `http://localhost:8080/actuator/health`
- Swagger UI / OpenAPI: `http://localhost:8080/swagger-ui.html`

### 4. Start the Web Console

```bash
cd apps/web
npm ci
npm run dev
```

Open `http://localhost:5173` in your browser. For local development (`LOCAL` auth strategy), default seed accounts are `admin` / `admin` and `analyst` / `analyst` (**change immediately before any non-local deployment**).

> **Fresh database note**: the Flyway migrations create the accounts but never write a password (`local_credential.password_hash` is empty, so every login returns `AUTH_INVALID_CREDENTIALS`). If your local database has just been initialised, run the same one-time bootstrap the quickstart uses, or have an administrator reset it in the console:
>
> ```sql
> UPDATE local_credential lc
> SET password_hash = CASE ui.login_name WHEN 'admin' THEN '{noop}admin' WHEN 'analyst' THEN '{noop}analyst' END,
>     password_algorithm = 'NOOP_LEGACY', force_change = false, updated_at = CURRENT_TIMESTAMP
> FROM user_identity ui
> WHERE ui.id = lc.user_identity_id AND ui.identity_type = 'LOCAL'
>   AND ui.login_name IN ('admin', 'analyst') AND (lc.password_hash IS NULL OR lc.password_hash = '');
> ```

### 5. Connect Your AI Agent via `/mcp` + Skills

1. **Install Companion Skills** (e.g., for Claude Code):
   ```bash
   cp -r skills/{using-whartonto,fde-problem-to-model,whartonto-domain-modeling,whartonto-action-design,whartonto-data-access,whartonto-data-analysis,whartonto-action-ops} ~/.claude/skills/
   ```
2. **Connect to `/mcp`**:
   - **Personal Access Token (fastest)**: In the Web Console, go to **Profile → Personal Access Tokens**, generate a `whonto_` token with `mcp` and relevant domain scopes, and configure your MCP client:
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
   - **OAuth 2.1 (Authorization Code + PKCE)**: Standards-compliant MCP clients automatically discover `/.well-known/oauth-protected-resource` and `/.well-known/oauth-authorization-server` on `http://localhost:8080/mcp` and complete browser consent with zero manual token copying. See [MCP OAuth Guide](./docs/mcp-oauth.md).

---

## Documentation

- **Agent & MCP Integration**
  - [MCP Server Overview](./docs/mcp-server.md)
  - [MCP OAuth 2.1 & Client Registration](./docs/mcp-oauth.md)
  - [MCP Tools Reference (v2)](./docs/mcp-tools-v2.md)
  - [WHartOnto Agent Skills Guide](./skills/README.md)
- **Deployment & Operations**
  - [Kubernetes & Helm Chart Deployment](./docs/k8s-deployment.md) ([Helm Chart README](./infra/helm/whartonto/README.md))
  - [External JDBC Drivers Setup (MySQL / Oracle)](./infra/drivers/README.md)
  - [Container Image Mirrors Guide](./docs/docker-registry-mirrors.md)
- **Contributing & Security**
  - [Contributing & Local Development Guide](./CONTRIBUTING.md)
  - [Security Policy](./SECURITY.md)

---

## License & Commercial Inquiries

WHartOnto is licensed under the **[WHartOnto Open Source License](./LICENSE)** (bilingual English & Chinese), built on **Apache License 2.0** with additional commercial terms:

1. **Free Below Scale Thresholds**: Personal use and non-commercial research (academic research, benchmarking, evaluation, and teaching) are always exempt. Businesses and organizations may also use WHartOnto freely—both internally and to provide products or services to third parties—as long as consolidated Total Funding and Annual Revenue of you and your Affiliates each do not exceed **USD 1,000,000**.
2. **Commercial License Above Thresholds**: If consolidated Total Funding or Annual Revenue exceeds **USD 1,000,000**, a separate written commercial license from **Shandong Maigang Data System Co., Ltd. (山东麦港数据系统有限公司)** is required before commencing or continuing any use.
3. **Attribution Requirement**: Providing products or services to third parties without a separate commercial license requires prominently displaying `"Powered by WHartOnto"` linked to `https://github.com/mgdaaslab/whartonto`.

Companion Agent Skills (`skills/`) are licensed under the standard **Apache License 2.0** for unrestricted ecosystem adoption. See [NOTICE](./NOTICE) and [THIRD-PARTY-LICENSES.md](./THIRD-PARTY-LICENSES.md) for third-party attribution and external JDBC driver details.

For commercial licensing or **Pro Edition** inquiries, please open a discussion or contact **Shandong Maigang Data System Co., Ltd. (山东麦港数据系统有限公司)** via official repository channels.

<sub>All third-party product names, logos, and trademarks mentioned in this repository are the property of their respective owners and are used solely for identification and interoperability reference.</sub>
