# Repository Guidelines

## Project Structure & Module Organization

WHartOnto is organized as a small multi-service repository. The Spring Boot API lives in `services/api`, with Java source under `src/main/java/com/mgdaas/whartonto`, MyBatis XML mappers in `src/main/resources/mapper`, Flyway migrations in `src/main/resources/db/migration`, and API tests in `src/test/java`. The React console lives in `apps/web`; source is split into `src/api`, `src/components`, `src/navigation`, `src/pages`, `src/styles`, `src/utils`, and shared test setup in `src/test`. Playwright specs are in `apps/web/tests/e2e`. Companion Agent Skills live in `skills`, infrastructure files (Docker Compose, Quickstart, external JDBC driver mount dir, and Helm chart) in `infra`, helper/verification scripts in `scripts`, and documentation/design specs in `docs`.

## Build, Test, and Development Commands

From the repository root, start local dependencies with:

```powershell
docker compose -f infra/docker-compose.yml up -d postgres redis opensearch
```

For the API:

```powershell
cd services/api
mvn test
mvn spring-boot:run
```

For the web app:

```powershell
cd apps/web
npm install
npm run dev
npm test
npm run typecheck
npm run build
npm run test:e2e
```

For a one-command full Docker sandbox (no local JDK/Maven/Node required), use `docker compose -f infra/quickstart.yml up -d --build`.

Use `.\scripts\check.ps1` before opening a PR; it runs UTF-8 encoding checks (`scripts/check-encoding.mjs`), shell script EOL checks (`scripts/check-shell-eol.ps1`), backend tests, frontend unit tests, production build, and Playwright E2E. If Playwright browsers are missing, run `npx playwright install chromium` from `apps/web`.

## Coding Style & Naming Conventions

Use Java 21 and Spring Boot 3 conventions in the API: package by domain (`ontology`, `project`, `identity`), name controllers `*Controller`, services `*Service`, mappers `*Mapper`, and tests `*Tests`. Frontend code uses TypeScript, React, Vite, and TanStack Query. Name React components in PascalCase, hooks as `useSomething`, test files as `*.test.ts` or `*.test.tsx`, and E2E specs as `*.spec.ts`. Keep formatting consistent with nearby files: 2-space indentation in TypeScript/CSS and standard Java indentation in API code.

## Frontend Design System & UI Specifications

All frontend pages, components, and visual interactions must follow the design token system and styling conventions in `apps/web/src/styles/app.css` (guarded by `apps/web/src/styles/appCss.test.ts`). Reuse the existing CSS custom properties for the aurora brand gradient palette (`#0187e2` -> `#14d071`), ambient mesh, surface-card elevation, dot-grid canvas, dual light/dark themes, and ontology semantic type colors (`--type-object`, `--type-action`, `--type-event`, `--type-rule`, and links) instead of hardcoding ad-hoc colors or surface styles.

## Database Migrations

Do not modify historical Flyway migration SQL files once they are part of the migration history. Any database schema or data change, including additions and fixes, must be introduced by adding a new versioned migration under `services/api/src/main/resources/db/migration` instead of editing an existing `V*.sql` file. Because H2-based backend tests disable Flyway and load schema/seed mirrors from `services/api/src/test/resources/schema*.sql` and `data.sql`, update those test mirrors alongside any schema or seed migration.

## Frontend Error Handling

API request errors are reported globally by the TanStack Query `QueryClient` in `apps/web/src/api/queryClient.ts`. Do not add `onError: showErrorToast` to ordinary queries or mutations, because that duplicates the global toast and can show two identical error popups for one failed request. Page-level `onError` handlers should be used only when the page needs extra local state cleanup, a different user-facing message, or another side effect; in those cases, suppress the global toast with `suppressGlobalErrorToastMeta` or avoid calling `showErrorToast` twice. Local validation errors that do not come from an API request, such as missing form fields, may still call `showErrorToast` directly from the page.

## Testing Guidelines

Backend tests use JUnit/Spring Boot, H2 for lightweight tests, and Testcontainers for PostgreSQL contracts. Frontend unit and component tests use Vitest with Testing Library; E2E uses Playwright. Add or update tests beside the behavior you change, especially for API contracts, ontology workflow logic, navigation, and canvas interactions.

## Commit & Pull Request Guidelines

Recent history mostly follows Conventional Commit prefixes such as `feat:`, `fix:`, `docs:`, and `chore:`. Prefer concise, imperative subjects, for example `feat: add ontology branch diff`. PRs should describe the user-visible change, list verification commands, link related issues or design docs, and include screenshots or short recordings for UI changes.

## Security, Encoding & Configuration Tips

Do not commit local secrets, generated logs, machine-specific IDE files, or external GPL/proprietary JDBC driver JARs (`infra/drivers/*.jar`). Keep all text files encoded in UTF-8 without BOM (avoid Windows PowerShell 5.1 `Get-Content`/`Set-Content` round-trips on non-ASCII files; verify with `node scripts/check-encoding.mjs`) and keep `.sh` scripts in LF line endings (`scripts/check-shell-eol.ps1`). Adjust only local shell state for JDK 21 / Maven paths unless changing the shared toolchain intentionally.
