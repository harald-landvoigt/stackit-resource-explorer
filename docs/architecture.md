# Architecture, Performance & Quality Standards

Overview of the **STACKIT Resource Explorer** architecture, database and runtime optimizations, and resilient scraping standards. For formal architectural decision records, see [docs/adr/README.md](adr/README.md). Return to the [project README](../README.md) for a high-level overview.

---

## Architecture Overview

```
┌───────────────────────────┐         ┌───────────────────────────┐
│   AI Agents (MCP Clients) │         │  Angular Web Application  │
│ Claude Code · VS Code ·   │         │   (Port 8081 via Nginx)   │
│ Cursor · Antigravity      │         │                           │
└─────────────┬─────────────┘         └─────────────┬─────────────┘
              │ POST /mcp (JSON-RPC 2.0)            │ /resources
              │                                     ▼
              │                       ┌───────────────────────────┐
              └──────────────────────►│   Quarkus Backend (JVM)   │
                                      │        (Port 8080)        │
                                      └───────┬───────────┬───────┘
                                              │           │
                 Scrapes Cloud                │           │ Persists / Queries
                                              ▼           ▼
                              ┌──────────────────┐    ┌──────────────────────┐
                              │   STACKIT APIs   │    │ PostgreSQL Database  │
                              │  - Resource Mgr  │    │     (Port 5432)      │
                              │  - IaaS (VM/VPC) │    └──────────────────────┘
                              │  - Block Storage │
                              │  - Load Balancer │
                              │  - ObjectStorage │
                              │  - IAM / SA      │
                              │  - DNS           │
                              │  - Databases     │
                              │  - SKE (K8s)     │
                              │  - Cost API v3   │
                              └──────────────────┘
```

- **Backend (`backend/`)**: Quarkus (Java 21) REST API, MCP endpoint, and scheduled scraper engine. See [backend/README.md](../backend/README.md).
- **Frontend (`frontend/`)**: Angular 21 (Angular Material M3) single-page application served via Nginx reverse proxy. See [frontend/README.md](../frontend/README.md).
- **Database**: PostgreSQL with Flyway-managed schema migrations and GIN full-text search indexing.

---

## High-Performance Architecture & Flyway Migrations

- **Single-Query Aggregations (`GROUPING SETS`)**: Aggregations across all four dimensions are consolidated into a single native SQL query using PostgreSQL `GROUPING SETS ((type), (region), (status), (project_id))` over a single filtered CTE, eliminating multiple database round-trips.
- **Write Amplification & GIN Index Elimination**: `StackitResourceRepository.persistOrUpdate` performs diff detection on incoming resources to skip writes when fields have not changed, eliminating unnecessary `tsvector` regeneration and PostgreSQL GIN index churn. Batch persistence is supported via `persistOrUpdateAll`.
- **Concurrency Control & Thundering Herd Protection**: All 11 scrapers run with `concurrentExecution = Scheduled.ConcurrentExecution.SKIP` and `AtomicBoolean` run guards. Startup delays (`stackit.*.delay`) are staggered (0s to 5m) across scrapers to honor dependency order (e.g. Compute before Public IPs and Disks; VPCs before SKE).
- **Java 21 Virtual Threads**: Outbound HTTP calls for IAM service account token/key auditing and S3 bucket data-plane enrichment run concurrently on Virtual Threads via `Executors.newVirtualThreadPerTaskExecutor()`.
- **HTTP & Key Caching**: Re-reading and JSON parsing of the scraper service account keyfile is cached in `StackitSdkConfig`. A shared base `OkHttpClient` is configured with connection pooling, 15s connect, 30s read/write, and 60s call timeouts.
- **Frontend Performance**: All template loops use modern Angular `@for (...; track ...)` blocks; `App` runs with `ChangeDetectionStrategy.OnPush`; expensive view helpers (`objectKeysCache`, `ipHistoryCache`, `formattedPolicyCache`) are memoized with `WeakMap` and `Map`.
- **Versioned Flyway Migrations**:
  - `V1.0.0__init_schema_and_fts_gin_index.sql`: Schema, table, and GIN full-text index.
  - `V1.1.0__cleanup_duplicate_storage_resources.sql`: Deduplication for storage resources.
  - `V1.2.0__add_performance_btree_indexes.sql`: B-Tree indexes on `created_at DESC`, `updated_at DESC`, and active partial indexes on `(type, deleted_at)`, `(region, deleted_at)`, `(status, deleted_at)`, and `(project_id, deleted_at)`.
  - `V1.2.1__sync_deleted_resources_status.sql`: Synchronizes status of soft-deleted resources.
  - `V1.2.2__normalize_region_names.sql`: Normalizes canonical region naming (`eu01`, `eu02`, `global`).
- Strict baseline control (`quarkus.flyway.baseline-on-migrate=false`) guarantees that initial migrations are never silently skipped on pre-existing non-empty databases.
- Hibernate ORM runs in `validate` mode to safeguard against schema drift.
- **Read-Only API Architecture**: Resource mutation endpoints (e.g. `POST /resources`) are eliminated; data ingestion is performed exclusively through internal scheduled cloud scrapers.

---

## Resilient Scraping & Code Quality Standards

All scrapers and backend services follow structured, non-blocking operational, complexity, and logging standards:

- **Cognitive Complexity (< 15)**: Every method across backend services, utilities, and scrapers must maintain a Cognitive Complexity strictly `< 15` (enforcing SonarLint rule `java:S3776`). Workflows with nested branching, loops, or complex error handling are decomposed into focused, single-responsibility helper methods.
- **Immutability & Final Modifiers**: All method parameters and local variables that are not reassigned must declare the `final` modifier.
- **Operational Progress (`INFO`)**: Scraper run start and completion, project hierarchy traversal, per-database engine/region dispatch, and discovered resource counts are logged at `INFO` level.
- **Permission Denials (`WARN`)**: When a service account lacks access to a specific service or project (HTTP 401/403, Unauthorized, Forbidden — excluding explicit HTTP 403 "Service not enabled" responses), a concise `WARN` log is issued with the project, region, and sanitized error message (`StackitConstants.cleanErrorMessage`), and the issue is recorded in `AccessIssueRegistry`. The scraper does not fail or abort; it proceeds with the remaining projects and regions.
- **Disabled / Unactivated Services (`DEBUG` / `INFO`)**: Only explicit disabled-service responses — HTTP 403 "Service not enabled" and explicit structured STACKIT HTTP 404 project-not-enabled SDK payloads (`project.not_found` for Object Storage v2, `resource not found: project` for IaaS v2) — are classified as `SERVICE_NOT_ENABLED`, logged at `DEBUG` or `INFO` without raising warnings, and allow clean `softDeleteMissing` (see [ADR-0003](adr/0003-access-status-service-not-enabled.md)). Bare or generic HTTP 404 responses are treated as unexpected failures (logged at `WARN`, skipping `softDeleteMissing`).
- **Data Validation & Resiliency (`WARN` / `ERROR`)**: Any schema anomalies, network timeouts, or unexpected API responses caught in exception blocks are strictly logged at `WARN` or `ERROR` level (never demoted to `INFO`) to guarantee visibility of suppressed issues.
- **Ephemeral S3 Credential Safety**: Dynamic S3 key management (`S3JitKeyManager`) enforces immediate deletion of minted access keys in `finally` and exception catch blocks if client configuration or connection fails partway, preventing credential leaks.

---

## Architecture Decision Records

See the [ADR index](adr/README.md) for documented architectural decisions:

- [ADR-0001: OIDC Authentication via Quarkus BFF (Hybrid Mode)](adr/0001-oidc-bff-authentication.md)
- [ADR-0002: MCP Server — Stateless Streamable HTTP (JSON-RPC 2.0) on `POST /mcp`](adr/0002-mcp-streamable-http-server.md)
- [ADR-0003: Access Status Page — distinct `SERVICE_NOT_ENABLED` state for disabled services](adr/0003-access-status-service-not-enabled.md)
