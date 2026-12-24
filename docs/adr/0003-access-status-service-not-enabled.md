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
2. **Registry:** new `AccessIssueRegistry.recordServiceNotEnabled(projectId, projectName, resourceType, region)`
   stores the status in the project × resource-type matrix and clears any previously active issue for that cell.
   It is deliberately **not** counted in `totalIssues` / `affectedProjectsCount` / `hasAccessIssues` — a disabled
   service is not a permission error and must not trigger the warning badge or the "Projects with Issues Only" filter.
3. **Scrapers:** every scraper that detects an explicit "Service not enabled" response via
   `StackitConstants.isServiceDisabled(...)` (compute, storage, vmdisks, network/ALB, network-vpc, public-ip,
   SKE, DNS zones, managed databases, and the billing/cost scrape) now records `SERVICE_NOT_ENABLED` instead of
   `ACCESSIBLE` when that branch hits. `isServiceDisabled` only matches the explicit "not enabled" phrasing of an
   HTTP 403 response; for SDK `ApiException`s a 404 is explicitly rejected (REST 403 ≠ SDK 404), and generic
   404/"not found"/"project.not_found" messages are not treated as disabled. Precedence per project/service cell:
   `ACCESS_DENIED` (permission problem) wins over `SERVICE_NOT_ENABLED`, which wins over `ACCESSIBLE`.
4. **Frontend:** the matrix badge maps the new status to the label **`DISABLED`** with a distinct **amber**
   style (`.status-service-not-enabled`, `#f59e0b`), alongside green `OK`, red `DENIED`, and grey `N/A`.

## Consequences

- The Access Status Page now shows an honest, non-green state for services that are simply not enabled for a
  project/region, without inflating the access-issue counters.
- Recovery semantics are unchanged: a later successful scrape overwrites the cell back to `ACCESSIBLE`, and a
  later permission error overwrites it to `ACCESS_DENIED` (recorded as an active issue).
