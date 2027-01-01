# Contributing to STACKIT Resource Explorer

Thank you for your interest in contributing to **STACKIT Resource Explorer**! Contributions—including bug reports, feature proposals, documentation improvements, and pull requests—are very welcome.

If you believe you have found a security vulnerability, please **do not** open a public issue. Follow the private disclosure instructions in [SECURITY.md](SECURITY.md).

---

## Prerequisites

- **Java 21** (Eclipse Temurin recommended) and the included Maven Wrapper (`./mvnw`)
- **Docker** (required for Quarkus Dev Services / Testcontainers PostgreSQL integration tests and local Compose builds)
- **Node.js 22+** and **npm 11+** (for the Angular 21 frontend)

---

## Local Development & Verification

### Backend (Quarkus / Java 21)

```bash
cd backend
./mvnw test         # Run unit and integration test suite (requires Docker for @QuarkusTest PostgreSQL)
./mvnw quarkus:dev  # Start dev mode with hot reload (Dev UI at http://localhost:8080/q/dev/)
```

In `%dev` and `%test` profiles, `stackit.sdk.service-account-key-path` defaults to `../../.keys/scraper.json` (which resolves to `.keys/scraper.json` one directory above the repository root) unless overridden via `STACKIT_SERVICE_ACCOUNT_KEY_PATH`.

### Frontend (Angular 21 / Vitest)

```bash
cd frontend
npm install --legacy-peer-deps
npm test -- --watch=false   # Run Vitest unit tests
npm run build               # Verify production build and style/bundle budgets
npm start                   # Start dev server on http://localhost:4200 (proxies /resources and /auth to :8080)
```

*(Note: `--legacy-peer-deps` is used to satisfy transient wasm peer requirements during npm installation).*

### Full Stack with Docker Compose

```bash
cd docker
cp .env.example .env
# Set STACKIT_KEY_FILE=/path/to/your/sa-key.json in .env
docker compose up -d --build
```

---

## Code & Quality Standards

### Backend Standards
- **Cognitive Complexity (< 15)**: Keep every method below Cognitive Complexity 15 (SonarLint `java:S3776`) by extracting cohesive, single-responsibility helpers.
- **Immutability**: Declare `final` on method parameters and local variables that are not reassigned.
- **Structured Logging**:
  - Log operational progress at `INFO` level. Log explicitly disabled optional services detected via `StackitConstants.isServiceDisabled(e)` (HTTP `403` `"Service not enabled"` or structured STACKIT HTTP `404` project-not-enabled payloads `project.not_found` / `resource not found: project`, see [ADR-0003](docs/adr/0003-access-status-service-not-enabled.md)) at `DEBUG` or `INFO` level without raising warnings; bare or generic HTTP `404` responses are treated as unexpected failures.
  - Log HTTP `401` / `403` permission denials (excluding explicit `"Service not enabled"` responses) at `WARN` level and record them in `AccessIssueRegistry`.
  - Always sanitize upstream SDK/REST exceptions with `StackitConstants.cleanErrorMessage(e)` before logging so multiline HTTP response headers and tokens are never written to logs.
  - Never demote unexpected exception catch blocks to `INFO`; log unexpected failures at `WARN` or `ERROR` level.
- **Exhaustive Pagination & Safe Soft-Deletion**: Always follow API pagination to completion with loop and safety-limit guards. Only invoke `StackitResourceRepository.softDeleteMissing(...)` when a project scrape completes cleanly without permission errors, transient `5xx`/`IOException` failures, or truncated paging.
- **Scheduling & Concurrency**: Annotate scheduled scrapers with `concurrentExecution = Scheduled.ConcurrentExecution.SKIP`, guard execution with an `AtomicBoolean`, and assign staggered startup delays (`stackit.*.delay`).
- **Database Schema Integrity**: Add schema changes as versioned Flyway migrations under `backend/src/main/resources/db/migration/`. Hibernate ORM runs in `validate` mode with `quarkus.flyway.baseline-on-migrate=false`.
- **Read-Only Resource API Boundary**: Do not expose resource mutation endpoints or invoke credential-minting endpoints (such as SKE `/credentials` or `/kubeconfig`).

### Frontend Standards
- Use standalone Angular components, Signals (`signal`, `computed`), and `ChangeDetectionStrategy.OnPush`.
- Use modern built-in `@for (...; track ...)` control flow and keep component formatting aligned with [frontend/.prettierrc](frontend/.prettierrc).
- Stay strictly within [frontend/angular.json](frontend/angular.json) production build budgets (`anyComponentStyle`: `32kB` warning / `48kB` error; `initial`: `800kB` warning / `1.5MB` error).

---

## Pull Request & Commit Guidelines

1. Branch from `main` using a descriptive branch name (e.g. `feat/...`, `fix/...`, `docs/...`).
2. Follow **Conventional Commits** for commit messages (e.g., `feat(ske): ...`, `fix(scrapers): ...`, `docs: ...`, `chore: ...`).
3. Ensure backend tests (`./mvnw test`), frontend unit tests (`npm test -- --watch=false`), and the frontend production build (`npm run build`) pass before opening a pull request; CI enforces `./mvnw test` and `npm run build` on pull requests targeting `main`.
4. Update [README.md](README.md), the relevant guides under `docs/`, [backend/README.md](backend/README.md), and [frontend/README.md](frontend/README.md) whenever adding scrapers, configuration properties, API fields, or UI features.
5. Never commit service account keys, customer UUIDs, internal hostnames, or personal identifiers in code, tests, screenshots, or documentation examples.

---

## License

By contributing to STACKIT Resource Explorer, you agree that your contributions will be licensed under the [Apache License, Version 2.0](LICENSE).
