# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

WHartOnto（业务本体平台，正式全称「企业级智能业务本体平台」）is an enterprise business-ontology platform: a control-plane API plus a web console for modeling ontologies (object types, link types, properties) through a git-like branch/commit/proposal workflow, connecting JDBC data sources and mapping datasets directly onto ontology types for Funnel hydration into OpenSearch, and executing governed business actions on objects. The platform is Agent-native: any external agent (Claude, DSH, Cursor, enterprise-built agents) can operate the full lifecycle through MCP (`/mcp`, OAuth 2.1/PAT) plus the skills package (FDE discovery → modeling → action design → data access → analysis → execution); the built-in agent harness is a later roadmap item.

- `services/api` — Spring Boot 3.3 / Java 21 / MyBatis / Flyway / PostgreSQL control-plane API (with built-in OAuth 2.1 Authorization Server and 48-tool MCP server)
- `apps/web` — React 19 + TypeScript + Vite + TanStack Query console
- `skills` — Official WHartOnto Agent Skills directory (7 domain skills under Apache-2.0)
- `infra/docker-compose.yml` — local `postgres`, `redis`, `opensearch` (plus optional `api` under `--profile api`); `infra/quickstart.yml` — one-command full Docker sandbox; `infra/helm/whartonto` — production Kubernetes Helm chart
- `scripts/check.cmd` / `check.ps1` — full pre-PR verification (UTF-8 encoding, shell EOL, backend tests, frontend unit/build/E2E)

Code identifiers are English; UI strings, docs, and seed data are largely Chinese — match the existing language of whatever you touch.

## Environment

Ensure **JDK 21**, **Maven 3.9+**, and **Node.js 20+** are available on `PATH` (set `JAVA_HOME` / `MAVEN_HOME` in your local shell if they are not installed globally).

Start local dependencies (the API needs `postgres` and `redis` running):

```bash
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

## Commands

Backend (from `services/api`):

```bash
mvn test                                            # all backend tests
mvn test -Dtest=OntologyControllerTests             # single test class
mvn test -Dtest=OntologyControllerTests#methodName  # single test method
mvn spring-boot:run                                 # API at :8080, Swagger at /swagger-ui.html
```

Testcontainers on Windows Docker Desktop needs the Linux engine pipe: `DOCKER_HOST=npipe:////./pipe/docker_engine_linux` plus `-Dapi.version=1.40` (`check.ps1` sets this automatically). Container-backed tests skip entirely when Docker is unavailable.

Frontend (from `apps/web`):

```bash
npm run dev          # dev server at :5173, proxies /api and /actuator to :8080
npm test             # Vitest unit/component tests
npx vitest run src/pages/OntologyPage.canvasInteraction.test.tsx   # single test file
npm run typecheck
npm run build        # tsc -b && vite build
npm run test:e2e     # Playwright; starts its own vite dev server, API fully mocked
npx playwright test tests/e2e/ontology-proposal.spec.ts            # single E2E spec
```

Full pre-PR check (UTF-8 encoding → shell EOL → Playwright env → backend tests → frontend unit → build → E2E): run `.\scripts\check.cmd` from the repo root (from bash: `powershell -ExecutionPolicy Bypass -File scripts/check.ps1`). If Playwright browsers are missing, run `npx playwright install chromium` in `apps/web`.

Dev accounts are `admin/admin` and `analyst/analyst`; the seeded project id is `10000000-0000-0000-0000-000000000001`. Note that Flyway migrations create the seed accounts with an empty `local_credential.password_hash` — on a fresh local database, run the one-time credential bootstrap SQL documented in `README.md` (done automatically by `infra/quickstart.yml`).

## Backend Architecture

Package-by-domain under `com.mgdaas.whartonto`: `identity`, `project`, `ontology`, `integration`, `runtime`, `action`, `analysis`, `authz`, `mcp`, `ai`, `audit`, `system`, `health`, `common`. Every domain follows the same layering:

- `api/` — `*Controller` plus request/response records (DTOs)
- `service/` — `*Service` business logic
- `mapper/` — MyBatis mapper interfaces; XML lives in `src/main/resources/mapper/<domain>/`
- `model/` — domain records/enums

Cross-cutting pieces:

- Every endpoint returns the `ApiResponse<T>` envelope (`common/api`). Business errors are thrown as `AppException` (error code + message) and translated by `common/web/GlobalExceptionHandler`. Routes live under `/api/v1`, most scoped as `/api/v1/projects/{projectId}/...`.
- Browser auth uses the `LOCAL` strategy (`identity/auth`, Argon2id local credentials plus optional LDAP directory bind under `identity/ldap`) backed by opaque `AuthSession`s in Redis/memory (`WHARTONTO_SESSION` HttpOnly cookie + `X-XSRF-TOKEN` CSRF). Programmatic `/mcp` access supports PATs (`whonto_` tokens) and JWTs issued by the built-in OAuth 2.1 Authorization Server (`identity/oauth`). Authorization is two-tier: system-level roles (`SystemPermissionPolicy`) and per-project roles (`PROJECT_ADMIN` / `ONTOLOGY_EDITOR` / `ANALYST` / `VIEWER`) mapped to `ProjectPermission` sets in `project/security/ProjectPermissionPolicy`, plus object/property data-level policies (`authz`).
- The core domain is the git-like ontology workflow (`ontology/service`): branches → commits → merge proposals → review/publish producing immutable `OntologyVersion`s; `OntologyDiffApplier` applies proposal diffs. Canvas node positions persist via `CanvasLayout`.
- The `integration` and `runtime` domains cover JDBC data sources (PostgreSQL/MySQL/Oracle/SQL Server connectors with AES-256-GCM encrypted `DataSourceSecret`s), schema discovery (`DataDataset` / `DataField`), direct dataset-to-ontology object & link mappings (`MappingDraftService`, `MappingValidationService`), and direct Funnel hydration (`MappingHydrationService` → `DatasetVersionService` → `FunnelRunService` → OpenSearch indexing).
- The `ai` and `mcp` domains hold per-project AI provider/model configs, `VibeModelingService` (`ModelingToolRegistry`), and the Streamable HTTP MCP server (`McpToolCatalog`, 48 structured tools documented in `docs/mcp-server.md`) exposing navigation, project ops, ontology read/write, data integration, object query/aggregation, and action tools.

## Database Migrations

- NEVER edit a historical `V*.sql` under `services/api/src/main/resources/db/migration` — any schema or data change gets a new versioned migration. `FlywayMigrationContractTests` pins checksums and contract expectations of historical migrations and fails on edits.
- Backend tests run on H2 in PostgreSQL mode with Flyway disabled; the test schema comes from hand-maintained mirrors under `services/api/src/test/resources/schema*.sql` and `data.sql`. A migration that changes schema or seed data must update those mirrors too, or H2-based tests won't see it.
- Compatibility with real PostgreSQL is verified by Testcontainers tests, which skip without Docker.

## Frontend Architecture

- UI Styling & Design Tokens: Reuse the CSS custom properties and component styles defined in `apps/web/src/styles/app.css` (verified by `apps/web/src/styles/appCss.test.ts`), covering the aurora brand gradient palette (`#0187e2` -> `#14d071`), ambient mesh, surface-card elevation, dual light/dark themes, and ontology semantic type colors (`--type-object`, `--type-action`, `--type-event`, `--type-rule`).
- `src/api/client.ts` is the single fetch wrapper: it unwraps the `ApiResponse` envelope, sends session cookies (`credentials: 'include'`), and attaches `X-XSRF-TOKEN` on mutating requests. `src/api/hooks.ts` holds the TanStack Query hooks; `src/api/permissions.ts` mirrors backend permissions for menu/page gating.
- Global API error toasts come from the QueryClient caches in `src/api/queryClient.ts`. Do NOT add `onError: showErrorToast` to ordinary queries/mutations — that duplicates the global toast. Use a page-level `onError` only for extra cleanup or a different message, and suppress the global toast with `suppressGlobalErrorToastMeta`. Local (non-API) validation errors may call `showErrorToast` directly.
- Pages in `src/pages` co-locate non-React logic in plain TS modules beside the page (`canvasModel.ts`, `ontologyWorkflow.ts`, `aiToolEvents.ts`) with their own unit tests. The ontology canvas is built on `@xyflow/react`.
- Navigation is data-driven: `src/navigation/menu.ts` renders menu items served by the project menu-items API.
- Playwright E2E specs (`tests/e2e/*.spec.ts`) mock every API call with `page.route` — no backend needed; they exercise real console flows in the browser.

## Conventions

- Java: `*Controller`, `*Service`, `*Mapper`, tests `*Tests`; package by domain. TypeScript: PascalCase components, `useSomething` hooks, `*.test.ts(x)` unit tests, `*.spec.ts` E2E specs; 2-space indent in TS/CSS.
- Conventional Commits (`feat:`, `fix:`, `docs:`, `chore:`) with concise imperative subjects.
- Keep all text files UTF-8 without BOM (never round-trip non-ASCII files through Windows PowerShell 5.1 `Get-Content`/`Set-Content`; check with `node scripts/check-encoding.mjs`), keep `.sh` scripts in LF (`scripts/check-shell-eol.ps1`), and never commit external GPL/proprietary JDBC driver JARs (`infra/drivers/*.jar`).
- Add or update tests beside the behavior you change; API contracts, ontology workflow logic, navigation, and canvas interactions are the sensitive areas.
