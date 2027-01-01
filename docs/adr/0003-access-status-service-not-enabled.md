# ADR-0003: Access Status Page — distinct `SERVICE_NOT_ENABLED` state for disabled services

- **Status:** Accepted
- **Date:** 2026-12-24
- **Amended:** 2026-12-30 (Issue #61 / PR #62 — classify structured STACKIT HTTP 404 project-not-enabled payloads and sanitize SDK error logging)
- **Scope:** Project Access Matrix on the Access Issues tab (`GET /resources/access-issues`, `AccessIssueRegistry`, all resource scrapers)
- **Supersedes:** None

---

## Context & Problem Statement

When a STACKIT service is not enabled for a project/region, the service APIs answer either with HTTP 403 and a body such as
`{"status":403,"error":"Forbidden","message":"Service not enabled"}`, or — for specific STACKIT v2 APIs — with an explicit
structured HTTP 404 "project not enabled" payload (Object Storage v2 `"project.not_found"`, IaaS v2 `"resource not found: project"`).
Previously, scrapers treated disabled responses as *successful* probes: the `AccessIssueRegistry` recorded
`AccessStatus.ACCESSIBLE`, so the Access Status Page rendered the cell green (`OK`). That is misleading —
green signals "we can access and scrape this service", while a disabled service means "no data exists because
the service is off for this project/region". It must not be confused with a real permission problem
(`ACCESS_DENIED`, red), but it also must not look healthy.

Note: only explicit disabled-service signals count as disabled:
- HTTP 403 responses with `"Service not enabled"` / `"servicenotenabled"` / `"not enabled"`.
- Explicit structured STACKIT HTTP 404 "project not enabled" SDK `ApiException` payloads:
  - **Object Storage v2** (`listBuckets`): response body containing `"project.not_found"` (e.g. `{"detail":[{"key":"project.not_found","msg":"The project could not be found"}]}`).
  - **IaaS v2** (`listServers`, `listVolumes`, `listNetworks`, `listPublicIPs`): response body containing `"resource not found: project"` (e.g. `{"code":404,"msg":"resource not found: project"}`).

Bare/empty HTTP 404 responses and unrelated 404 payloads (e.g. `{"msg":"not found"}`, `{"msg":"bucket not found"}`, or
non-project resource errors such as `resource not found: server`) must **not** be classified as `SERVICE_NOT_ENABLED` —
otherwise enabled services would get a wrong amber `DISABLED` badge (false positive, see PR #57 review).

## Decision

Introduce a fourth access status, **`AccessStatus.SERVICE_NOT_ENABLED`**:

1. **Backend enum:** `AccessStatus` gains `SERVICE_NOT_ENABLED` between `ACCESS_DENIED` and `NOT_CHECKED`.
2. **Registry:** `AccessIssueRegistry` stores statuses per **project × resource type × region** (project-wide
   services use the `global` region) via `recordSuccess` / `recordServiceNotEnabled` / `recordFailure`, all of
   which take a `region` parameter. `recordServiceNotEnabled` clears any previously active issue for that
   project/type/region and is deliberately **not** counted in `totalIssues` / `affectedProjectsCount` /
   `hasAccessIssues` — a disabled service is not a permission error and must not trigger the warning badge or the
   "Projects with Issues Only" filter.
3. **Project/region distinction (PR #57 review fix):** the matrix cell aggregates the per-region statuses of each
   project × resource-type cell with precedence `ACCESS_DENIED` > `ACCESSIBLE` > `SERVICE_NOT_ENABLED`. A
   service that is disabled only in a single region (e.g. a project with SKE or IaaS v2 disabled in `eu02` but
   enabled in `eu01`) therefore keeps the cell `ACCESSIBLE` instead of wrongly showing `DISABLED`; the per-region
   breakdown is exposed as `regionStatuses` on each matrix row (`ProjectAccessMatrixRowDto`) and rendered as
   region chips (e.g. `eu02: DISABLED`) plus a tooltip with the full breakdown. `SERVICE_NOT_ENABLED` is shown for
   a cell only when the service is disabled in **all** recorded regions.
4. **Scrapers & log sanitization:** every scraper that detects an explicit disabled-service response via
   `StackitConstants.isServiceDisabled(...)` (compute, storage, vmdisks, network/ALB, network-vpc, public-ip,
   SKE, DNS zones, managed databases, and the billing/cost scrape) records the outcome **per region**.
   `IamResourceScraper` also uses `StackitConstants.isServiceDisabled(e)` with `log.debug(...)` for its Object
   Storage S3 credentials group check (`handleS3CredentialsGroupScrapeError`) for consistency with
   `StorageResourceScraper`.
   - `StackitConstants.isServiceDisabled(Throwable)` matches explicit HTTP 403 `"Service not enabled"` /
     `"servicenotenabled"` / `"not enabled"` responses as well as explicit structured STACKIT HTTP 404
     "project not enabled" SDK `ApiException` payloads (`"project.not_found"` for Object Storage v2 and
     `"resource not found: project"` for IaaS v2). `isServiceDisabled(String)` remains strict and matches only
     the explicit `"Service not enabled"` / `"servicenotenabled"` / `"not enabled"` phrasing.
   - Explicitly disabled regions are logged at `DEBUG` (SDK/DNS scrapers) or `INFO` (Database/SKE scrapers)
     without `WARN` logs and without blocking `softDeleteMissing(...)`.
   - Bare/empty HTTP 404 responses and unrelated 404 payloads (e.g. `{"msg":"not found"}`,
     `{"msg":"bucket not found"}`, `resource not found: server`) are **not** treated as disabled — they are
     logged as unexpected failures via `StackitConstants.cleanErrorMessage(e)` at `WARN` and skip
     `softDeleteMissing(...)`.
   - All scrapers sanitize upstream exceptions through `StackitConstants.cleanErrorMessage(Throwable)` (which
     delegates non-empty SDK `ApiException` response bodies through `cleanErrorMessage(String)`) so multiline
     HTTP response headers and tokens are never written to application logs or `AccessIssueRegistry`.
5. **Frontend:** the matrix badge maps the new status to the label **`DISABLED`** with a distinct **amber**
   style (`.status-service-not-enabled`, `#f59e0b`), alongside green `OK`, red `DENIED`, and grey `N/A`. Cells with
   per-region deviations additionally render `.matrix-region-chip` entries (e.g. `eu02: DISABLED`) and a tooltip
   listing all regions.

## Consequences

- The Access Status Page now shows an honest, non-green state for services that are simply not enabled for a
  project/region, without inflating the access-issue counters.
- Region scoping is explicit: a project cell is `SERVICE_NOT_ENABLED` only when every recorded region reports the
  service as disabled; mixed outcomes (e.g. SKE disabled in `eu02`, accessible in `eu01`) keep the cell
  `ACCESSIBLE` and surface the disabled region via `regionStatuses` chips/tooltip.
- Recovery semantics are unchanged per region: a later successful scrape overwrites the region entry back to
  `ACCESSIBLE`, and a later permission error overwrites it to `ACCESS_DENIED` (recorded as an active issue).

---

## Amendments

### 2026-12-30 — Structured HTTP 404 Project-Not-Found Classification & SDK Log Sanitization (Issue #61 / PR #62)

- **Background:** Commit `2d57104` previously rejected all SDK HTTP 404 responses in `StackitConstants.isServiceDisabled(...)`
  to prevent false positives from bare empty HTTP 404 responses caused by the deprecated IaaS v1 `eu02` endpoint
  (later fixed in #59). However, Object Storage v2 and IaaS v2 legitimately return structured HTTP 404 payloads
  instead of HTTP 403 `"Service not enabled"` when a service is not enabled/initialized for a project in a region,
  which caused those regions to display grey `N/A` (`NOT_CHECKED`), emit hourly `WARN` logs, and skip
  `softDeleteMissing(...)`.
- **Classification update:** `StackitConstants.isServiceDisabled(Throwable)` now delegates SDK `ApiException`
  checks to `isApiExceptionServiceDisabled` and `isStructuredProjectNotFound`, matching HTTP `404` responses whose
  response body or message contains:
  - `"project.not_found"` (Object Storage v2, e.g. `{"detail":[{"key":"project.not_found","msg":"The project could not be found"}]}`)
  - `"resource not found: project"` (IaaS v2, e.g. `{"code":404,"msg":"resource not found: project"}`)
  `isServiceDisabled(String)` remains strict (matching only explicit `"Service not enabled"` / `"servicenotenabled"` /
  `"not enabled"` phrasing without bare HTTP 404 matching), and bare/empty or unrelated HTTP 404 payloads remain excluded.
- **SDK error log sanitization:** `StackitConstants.cleanErrorMessage(Throwable)` now delegates non-empty SDK
  `ApiException` response bodies through `cleanErrorMessage(String)` (stripping multiline HTTP response headers,
  redacting tokens/secrets, and truncating to 500 characters). `StorageResourceScraper`, `NetworkResourceScraper`,
  and `IamResourceScraper` (including `handleS3CredentialsGroupScrapeError`, which now also uses
  `StackitConstants.isServiceDisabled(e)` + `log.debug(...)`) were updated to log via `cleanErrorMessage(e)` and
  check permissions via `StackitConstants.isPermissionIssue(e)`.

---

## References

- `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/config/StackitConstants.java` — `isServiceDisabled`, `isPermissionIssue`, and `cleanErrorMessage`
- `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/access/AccessStatus.java`, `AccessIssueRegistry.java`, `ProjectAccessMatrixRowDto.java` — access status model and per-region matrix aggregation
- [docs/features.md](../features.md) — Access Issues View & Project Status Matrix
- [docs/architecture.md](../architecture.md) — Resilient scraping & code quality standards
- [backend/README.md](../../backend/README.md) — scraper behavior, logging standards, and `GET /resources/access-issues`
- [frontend/README.md](../../frontend/README.md) — Access Issues tab status badges and region chips
- [CONTRIBUTING.md](../../CONTRIBUTING.md) — structured logging and soft-delete guidelines
- [SECURITY.md](../../SECURITY.md) — log and error sanitization safeguards
