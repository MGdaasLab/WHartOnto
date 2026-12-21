# Contributing to WHartOnto

Thank you for your interest in contributing to WHartOnto! This guide covers local development setup, repository architecture, coding standards, verification workflows, and pull request guidelines.

---

## 1. Repository Layout

- `services/api` — Spring Boot 3 / Java 21 control plane API (`com.mgdaas.whartonto`), MyBatis XML mappers (`src/main/resources/mapper`), Flyway database migrations (`src/main/resources/db/migration`), and JUnit/Testcontainers suites (`src/test/java`).
- `apps/web` — React 19 + TypeScript + Vite console (`src/api`, `src/components`, `src/navigation`, `src/pages`, `src/styles`), Vitest unit tests, and Playwright E2E specs (`tests/e2e`).
- `skills` — Official WHartOnto Agent Skills directory, licensed under Apache 2.0 (`.agents/skills/` holds synced local copies verified by hash).
- `infra` — Docker Compose stacks (`infra/docker-compose.yml`), external JDBC driver mount directory (`infra/drivers`), and production Helm chart (`infra/helm/whartonto`).
- `scripts` — Cross-platform verification and local helper scripts.
- `docs` — Deployment guides, MCP specifications, and architecture design documents.

---

## 2. Local Development Setup

### Toolchain Prerequisites

- **JDK 21** and **Apache Maven 3.9+** (`java -version` and `mvn -version` on `PATH`)
- **Node.js 22+** and **npm**
- **Docker** and **Docker Compose**

### Starting Local Dependencies

```bash
cp .env.example .env
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

### Running the Backend API (`services/api`)

Default local session configuration:

```bash
export WHARTONTO_AUTH_STRATEGY=LOCAL
export WHARTONTO_AUTH_SESSION_STORE=redis
export WHARTONTO_AUTH_COOKIE_SECURE=false   # local HTTP dev only

cd services/api
mvn test
mvn spring-boot:run
```

> **MySQL / Oracle JDBC Drivers in Local Dev**: Because GPLv2 (`mysql-connector-j`) and Oracle (`ojdbc11`) drivers are not bundled in default builds, either place the vendor `.jar` files in `infra/drivers/` or run Maven locally with `-Plocal-proprietary-drivers` (never enable this profile when publishing artifacts or images).

### Running the Web Console (`apps/web`)

```bash
cd apps/web
npm ci
npm run dev
```

Vite serves the console at `http://localhost:5173` and proxies `/api` to `http://localhost:8080`.

### Syncing Agent Skills

Whenever files inside `skills/` are updated, synchronize and verify the local skill copies:

```bash
node skills/using-whartonto/assets/sync-skills.mjs
node skills/using-whartonto/assets/verify-routing.mjs
```

---

## 3. Coding Conventions & Guardrails

### Database Migrations (Strict Rule)

- **Never modify historical Flyway migration files** (`V*.sql`) under `services/api/src/main/resources/db/migration`.
- Introduce every schema or seed change via a **new versioned migration** (`V<next>__<description>.sql`).

### Backend Conventions

- Package by domain (`ontology`, `action`, `runtime`, `integration`, `analysis`, `ai`, `mcp`, `identity`, `authz`, `project`, `audit`, `system`).
- Name classes consistently: `*Controller`, `*Service`, `*Mapper`, and `*Tests`.
- Never store plaintext data source secrets in standard config columns; route sensitive fields through `DataSourceSecretService`.

### Frontend Design & Error Handling

- Reuse the CSS custom properties and styling conventions in [`apps/web/src/styles/app.css`](./apps/web/src/styles/app.css) for brand tokens, light/dark themes, elevation, and ontology semantic colors.
- Browser sessions must use HttpOnly cookies (`WHARTONTO_SESSION`) plus `X-XSRF-TOKEN`; never store tokens or passwords in `localStorage`.
- API errors are handled globally by `QueryClient` in `apps/web/src/api/queryClient.ts`. Do **not** attach `onError: showErrorToast` to standard queries/mutations unless suppressing the global toast via `suppressGlobalErrorToastMeta`.

---

## 4. Verification Before Submitting a PR

Run the full check suite from the repository root before opening a Pull Request:

```powershell
# Windows PowerShell / CMD
.\scripts\check.cmd
```

This runs shell EOL checks, script contracts, backend `mvn test`, frontend Vitest unit tests, production Vite build, and Playwright E2E tests (install browsers first if needed via `cd apps/web && npx playwright install chromium`).

---

## 5. Pull Request & Licensing Guidelines

- Follow **Conventional Commits** (`feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `chore:`).
- Keep PRs focused, include tests alongside behavioral changes, and attach screenshots for UI updates.
- By submitting a contribution, you agree that your contribution is licensed under the repository's [LICENSE](./LICENSE) (and any applicable Contributor License Agreement configured on the repository).
