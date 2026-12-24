# ADR-0003: Access Status Page — distinct `SERVICE_NOT_ENABLED` state for disabled services

- **Status:** Accepted
- **Date:** 2026-12-24
- **Scope:** Project Access Matrix on the Access Issues tab (`GET /resources/access-issues`, `AccessIssueRegistry`, all resource scrapers)
- **Supersedes:** None

---

## Context & Problem Statement

When a STACKIT service is not enabled for a project/region, the service APIs answer with HTTP 403 and a body such as
`{"status":403,"error":"Forbidden","message":"Service not enabled"}`.
Previously, scrapers treated these responses as *successful* probes: the `AccessIssueRegistry` recorded
`AccessStatus.ACCESSIBLE`, so the Access Status Page rendered the cell green (`OK`). That is misleading —
green signals "we can access and scrape this service", while a disabled service means "no data exists because
the service is off for this project/region". It must not be confused with a real permission problem
(`ACCESS_DENIED`, red), but it also must not look healthy.

Note: only the explicit HTTP 403 "Service not enabled" response counts as disabled. A generic 404 "not found"
(e.g. from IaaS/SKE SDK list calls such as `listServers`, `listVolumes`, `listNetworks`, `listPublicIPs`) can occur
for reasons other than "service not enabled" and must **not** be classified as `SERVICE_NOT_ENABLED` — otherwise
enabled services would get a wrong amber `DISABLED` badge (false positive, see PR #57 review).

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
   service that is disabled only in a single region (e.g. SKE project `c2cc46ae-…` disabled in `eu02` but enabled
   in `eu01`) therefore keeps the cell `ACCESSIBLE` instead of wrongly showing `DISABLED`; the per-region breakdown
   is exposed as `regionStatuses` on each matrix row (`ProjectAccessMatrixRowDto`) and rendered as region chips
   (e.g. `eu02: DISABLED`) plus a tooltip with the full breakdown. `SERVICE_NOT_ENABLED` is shown for a cell only
   when the service is disabled in **all** recorded regions.
4. **Scrapers:** every scraper that detects an explicit "Service not enabled" response via
   `StackitConstants.isServiceDisabled(...)` (compute, storage, vmdisks, network/ALB, network-vpc, public-ip,
   SKE, DNS zones, managed databases, and the billing/cost scrape) records the outcome **per region**.
   `isServiceDisabled` only matches the explicit "not enabled" phrasing of an HTTP 403 response; for SDK
   `ApiException`s a 404 is explicitly rejected (REST 403 ≠ SDK 404), and generic 404/"not found"/"project.not_found"
   messages are not treated as disabled.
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
