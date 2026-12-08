# Specification: SKE (Kubernetes) Resource Scraper

## 1. Context & Motivation
Managed Kubernetes is a core compute and orchestration workload in the STACKIT cloud ecosystem. Organizations run production and staging clusters across projects and regions (`eu01`, `eu02`) with varying Kubernetes versions, node pool configurations, autoscaling bounds, maintenance windows, hibernation schedules, and API server network access policies.

Currently, the STACKIT Resource Explorer catalogs VMs, VM disks, VPCs, load balancers, public IPs, S3 buckets, IAM identities/keys, DNS zones/record sets, managed databases, and billing summaries, while **STACKIT Kubernetes Engine (SKE)** remains an open item on the roadmap in [README.md](../../../README.md).

This track introduces a dedicated **SKE Resource Scraper** to:
1. Automatically discover and catalog all SKE clusters across accessible STACKIT projects and configured regions (`eu01`, `eu02`).
2. Index cluster Kubernetes control-plane versions, node pool topologies (machine types, OS images, min/max autoscaling bounds, disk sizes/types, availability zones, CRI, taints/labels), operational health states, hibernation states/schedules, maintenance schedules, and network/egress address ranges.
3. Cross-reference cluster VPC network IDs (`network.id`) against cataloged `network-vpc` entities in the same project to display human-readable VPC names.
4. Evaluate API server network exposure and cluster hygiene (`PUBLIC_API_NO_ACL`, `ACL_ALLOW_ALL_CIDR`, `PRIVILEGED_CONTAINERS_ENABLED`, `K8S_AUTO_UPDATE_DISABLED`, `OS_AUTO_UPDATE_DISABLED`).
5. Support native PostgreSQL Full-Text Search (FTS) across cluster names, Kubernetes versions, machine types, OS images, availability zones, egress CIDRs, security findings, and hibernation states, alongside rich Angular UI rendering and Project × Resource Type access tracking.

---

## 2. STACKIT SKE API v2, SDK Assessment & Pagination Analysis

### 2.1 Java SDK Assessment
- A dedicated `cloud.stackit.sdk:ske` Maven artifact is **not published** under `cloud.stackit.sdk` on Maven Central.
- Consistent with `DnsApiClient` and `DatabaseApiClient`, SKE integration will use a dedicated `SkeApiClient` built atop the shared `OkHttpClient` and `ResilientKeyFlowAuthenticator` configured in `StackitSdkConfig`.

### 2.2 Target Endpoints (SKE API v2 — Regional)
- **Default Base URL:** `https://ske.api.stackit.cloud` (`StackitConstants.DEFAULT_SKE_API_URL`, overridable via `stackit.ske.api-url`).
- **List Clusters:** `GET /v2/projects/{projectId}/regions/{region}/clusters`
- **Get Cluster (Optional Detail Lookup):** `GET /v2/projects/{projectId}/regions/{region}/clusters/{clusterName}` (URL-encoded via `HttpUrl.Builder.addPathSegment(...)`).
- **Strict Read-Only / Security Hygiene:**
  > [!CAUTION]
  > The scraper MUST NEVER invoke credential-minting or kubeconfig endpoints such as `/credentials`, `/kubeconfig`, or `/rotate-credentials`. Only read-only cluster metadata endpoints may be called.

### 2.3 IAM Permissions
- **Recommended Predefined Roles:** `ske.viewer`, `ske.auditor`, or organization/project `project.auditor` / reader roles.
- **Exact Read Permissions:**
  - `ske.cluster.list` (required for `GET /v2/projects/{projectId}/regions/{region}/clusters`)
  - `ske.cluster.get` (required for `GET /v2/projects/{projectId}/regions/{region}/clusters/{clusterName}`)
  - `ske.version.list` / `ske.project.get` (recommended read-only permissions when constructing granular project-level custom roles)

### 2.4 Pagination & Scrape Completeness (Explicit Multi-Strategy Paging)
> [!IMPORTANT]
> **Exhaustive paging is mandatory for scrape correctness**: After a successful project scrape, `softDeleteMissing` soft-deletes every SKE cluster not returned in the active scan (matching the repository completeness standard established in commit `935a288`). A truncated listing would falsely mark live clusters as `DELETED`.

- In STACKIT SKE v2, `ListClusters` returns `{"items": [ ... ]}` containing `Cluster` objects (unpaged by default in the current v2 specification, with defensive support for future or environment-specific pagination envelopes).
- **`SkeApiClient.listClusters(projectId, region)` Algorithm:**
  1. **Initial Request:** Send `GET /v2/projects/{projectId}/regions/{region}/clusters` with **no** speculative query parameters so unpaged SKE v2 endpoints succeed cleanly without rejecting unknown parameters.
  2. **Envelope Extraction:** Extract cluster objects from `items` (primary SKE v2 schema), `clusters` (defensive fallback), or a bare JSON array `[...]`.
  3. **Multi-Style Paging Support** (activated automatically whenever response metadata indicates more pages):
     - **Cursor / Token Paging** *(ALB pattern)*: Follow `nextPageId`, `nextPageToken`, `nextCursor`, or `cursor` (top-level or nested under `pagination`), forwarding the corresponding query parameter (`pageId`, `pageToken`, or `cursor`), tracked via a `seenCursors` set to abort on repeated cursors.
     - **Page-Number Paging** *(DNS / Database pattern)*: Follow `totalPages` or `pagination.totalPages` > current page, and use count-based fallback when `count` / `totalItems` / `pagination.totalRows` > total unique clusters collected so far, sending `page` and `pageSize` / `size` (default `100`, matching any server-echoed page size).
     - **Offset / Limit Paging** *(Resource Manager pattern)*: If `nextOffset` or (`limit` + `total` / `count`) indicates remaining items, advance `offset += pageItems.size()` until a short/empty page or total is reached.
  4. **Loop & Truncation Safety Guards:**
     - Deduplicate clusters across pages by unique key (`name`, falling back to `id`) via `seenClusterKeys`.
     - **Ignored-page guard:** If `page > 1` yields `0` new cluster keys, stop cleanly without duplicating items.
     - **Safety cap (`MAX_PAGES = 10_000`) & incomplete-scrape protection:** If `MAX_PAGES` is reached while the API still signals further pages—or if a repeated cursor aborts paging early—log a `WARN` and signal an incomplete scrape (throw a dedicated/checked exception or return an explicit truncation indicator) so `SkeResourceScraper` sets `context.succeeded = false` and **skips `softDeleteMissing`** rather than soft-deleting live clusters on unscraped pages.
- **OpenAPI Contract Check (Phase 2):** During implementation, verify against the live SKE v2 OpenAPI specification (`services/ske/v2`) whether explicit pagination query parameters are defined and align the primary query parameter name accordingly while retaining all defensive fallbacks.

### 2.5 Multi-Project & Multi-Region Coverage (All Projects × All Regions)
- **All Accessible Projects:**
  - `SkeResourceScraper` MUST obtain the complete project list from `StackitProjectDiscoveryService.discoverProjects()`, which recursively traverses the entire STACKIT organization and nested folder hierarchy using clamped-limit-aware offset/limit paging (`PAGE_SIZE = 50`, detecting the last page against the echoed `limit`) as well as single-project fallback.
  - Log the total count of discovered projects at scrape start and total SKE clusters cataloged across all projects and regions upon completion.
  - **Per-project fault isolation:** Any HTTP `401`/`403`, `404`, or `5xx`/`IOException` on one project MUST never abort scraping of remaining projects.
  - Log a `WARN` if any discovered `Project` has a null `projectId` rather than silently skipping it.
- **All Regions:**
  - `SkeResourceScraper` MUST dynamically iterate **every** region returned by `sdkConfig.getRegions()` (configured via `stackit.regions` / `STACKIT_REGIONS`, default `eu01,eu02`, trimmed/lowercased/deduplicated, with fallback `StackitConstants.DEFAULT_REGIONS`) — never hardcoding `eu01`.
  - Arbitrary additional regions (e.g., `eu03`) MUST work with zero code changes: `SkeApiClient` interpolates `{region}` dynamically into `/v2/projects/{projectId}/regions/{region}/clusters`, `StackitConstants.normalizeRegion` preserves unknown region codes verbatim, and `formatRegionLabel` falls back cleanly to the raw region code.
  - **Optional Region Discovery Check (Phase 2):** Verify during Phase 2 whether SKE v2 exposes a project/global `GET /v2/regions` discovery endpoint; if a live region-listing endpoint exists and is accessible, optionally union discovered regions with `sdkConfig.getRegions()` (otherwise `sdkConfig.getRegions()` remains the consistent single source of truth across all regional scrapers).
  - **Per-region isolation within a project:**
    - Always scrape every configured region for a project even if one region fails with `404`, `403`, or `500`, and persist all valid clusters discovered in the healthy regions (never discard healthy-region results).
    - If one region succeeds and another returns `isServiceDisabled` (`404`), keep `context.succeeded = true` so `softDeleteMissing` cleans up stale records.
    - If **any** region fails with `401`/`403`, a transient `5xx`/`IOException`, or a truncated/aborted paging loop, set `context.succeeded = false` so `softDeleteMissing` is skipped for that project and live clusters in the failed region are preserved.

---

## 3. Functional Requirements

### 3.1 Primary Resource: SKE Cluster (`ske`)
- **Entity Properties (`StackitEntity`):**
  - `type`: `StackitConstants.RESOURCE_TYPE_SKE` (`"ske"`), formatted in backend/frontend aggregations as `"Kubernetes Clusters"`.
  - `region`: Canonical region normalized via `StackitConstants.normalizeRegion(region)` (`eu01`, `eu02`).
  - `projectId`: STACKIT Project UUID.
  - `name`: Cluster name (e.g., `prod-k8s`).
  - `resourceId`: `effectiveRegion + "/" + clusterName` (e.g., `eu01/prod-k8s`).
    > [!IMPORTANT]
    > Including the canonical region prefix in `resourceId` is required so that two clusters with the same `name` in different regions (`eu01/app` and `eu02/app`) within the same project do not collide in `StackitResourceRepository.persistOrUpdate` duplicate pruning (`type = ?1 and projectId = ?2 and resourceId = ?3 and id != ?4`) or in `softDeleteMissing`.
  - `id`: Deterministic UUID derived from `UUID.nameUUIDFromBytes((projectId + "/" + effectiveRegion + "/" + clusterName).getBytes(StandardCharsets.UTF_8))`.
  - `status`: Normalized from `status.aggregated` by stripping any leading `"STATE_"` prefix:
    - `STATE_HEALTHY` → `HEALTHY`
    - `STATE_HIBERNATED` → `HIBERNATED`
    - `STATE_RECONCILING` → `RECONCILING`
    - `STATE_CREATING` → `CREATING`
    - `STATE_DELETING` → `DELETING`
    - `STATE_UNHEALTHY` → `UNHEALTHY`
    - `STATE_HIBERNATING` → `HIBERNATING`
    - `STATE_WAKINGUP` → `WAKINGUP`
    - Fallback `UNKNOWN` if `status.aggregated` is absent or blank (overridden to `StackitConstants.STATUS_DELETED` when soft-deleted).

### 3.2 Captured Cluster Metadata (`data` JSON Payload)
- **Core & Control Plane:**
  - `clusterId` (`resourceId` / cluster identifier), `name`
  - `kubernetesVersion` (`kubernetes.version`)
  - `allowPrivilegedContainers` (`kubernetes.allowPrivilegedContainers`)
  - `status` (normalized status string — allows `StackitResourceRepository.softDeleteMissing` and `StackitResourceService.mapToDto` to sync `data["status"]` to `"deleted"` upon soft deletion)
  - `rawAggregatedStatus` (`status.aggregated`)
  - `hibernated` (`status.hibernated` boolean, or `true` when `status` is `HIBERNATED`)
  - `creationTime` (`status.creationTime`)
  - `statusError` (`status.error` when present)
  - `labels` (cluster-level labels map when present)
- **Node Pools & Capacity Rollups:**
  - `nodepoolCount`: Total number of configured node pools
  - `minNodesTotal`: Sum of `minimum` across all node pools
  - `maxNodesTotal`: Sum of `maximum` across all node pools
  - `availabilityZones`: Distinct union of availability zones across all node pools
  - `nodepools`: List of `SkeNodepoolDto` entries capturing:
    - `name`
    - `machineType` (`machine.type` or `machineType`)
    - `osName` (`machine.image.name` or `osName`)
    - `osVersion` (`machine.image.version` or `osVersion`)
    - `minimum`, `maximum`, `maxSurge`, `maxUnavailable`
    - `volumeType` (`volume.type`), `volumeSize` (`volume.size`)
    - `availabilityZones`
    - `cri` (`cri.name` or `cri`)
    - `allowSystemComponents`
    - `labels`, `taints`
- **Maintenance:**
  - `autoUpdateKubernetes` (`maintenance.autoUpdate.kubernetesVersion`)
  - `autoUpdateMachineImage` (`maintenance.autoUpdate.machineImageVersion`)
  - `maintenanceStart` (`maintenance.timeWindow.start`)
  - `maintenanceEnd` (`maintenance.timeWindow.end`)
- **Hibernation:**
  - `hibernationSchedules`: List of schedule objects from `hibernation.schedules` (`start`, `end`, `timezone`)
- **Extensions & Networking:**
  - `aclEnabled` (`extensions.acl.enabled`)
  - `allowedCidrs` (`extensions.acl.allowedCidrs`)
  - `observabilityEnabled` (`extensions.observability.enabled` or `extensions.argus.enabled`)
  - `observabilityInstanceId` (`extensions.observability.instanceId` or `extensions.argus.argusInstanceId`)
  - `dnsEnabled` (`extensions.dns.enabled`)
  - `dnsZones` (`extensions.dns.zones`)
  - `networkId` (`network.id`)
  - `controlPlaneAccessScope` (`network.controlPlane.accessScope`, e.g., `PUBLIC`, `SNA`)
  - `egressAddressRanges` (`status.egressAddressRanges`)
  - `podAddressRanges` (`status.podAddressRanges`)
- **Infrastructure Cross-Referencing:**
  - `matchedVpcName`: Resolved during scraping by matching `networkId` against active `network-vpc` entities in the same project queried from `StackitResourceRepository` (via `resourceId` or `id`).
- **Security Findings (`securityFindings`):**
  Evaluate each cluster during mapping and record normalized finding codes:
  - `PUBLIC_API_NO_ACL`: `controlPlaneAccessScope` is not `"SNA"` (case-insensitive) and `aclEnabled` is not `true` (or `aclEnabled` is `true` with empty `allowedCidrs`).
  - `ACL_ALLOW_ALL_CIDR`: `aclEnabled` is `true` and `allowedCidrs` contains `"0.0.0.0/0"` or `"::/0"`.
  - `PRIVILEGED_CONTAINERS_ENABLED`: `kubernetes.allowPrivilegedContainers` is `true`.
  - `K8S_AUTO_UPDATE_DISABLED`: `maintenance.autoUpdate.kubernetesVersion` is explicitly `false`.
  - `OS_AUTO_UPDATE_DISABLED`: `maintenance.autoUpdate.machineImageVersion` is explicitly `false`.

### 3.3 Searchable Tags (`tags` JSON Map, GIN Weight `B`)
Populate concise, search-friendly tags alongside cluster-level labels:
- `platform`: `"kubernetes"`
- `k8s-version`: `<kubernetesVersion>` (when present)
- `nodepools`: `<nodepoolCount>`
- `nodes-range`: `"<minNodesTotal>-<maxNodesTotal>"` (when node pools exist)
- `hibernated`: `"true"` | `"false"`
- `acl-enabled`: `"true"` | `"false"`
- `access-scope`: `<controlPlaneAccessScope>` (when present)
- `auto-update-k8s`: `"true"` | `"false"` (when known)
- `auto-update-os`: `"true"` | `"false"` (when known)
- `observability`: `"enabled"` (when `observabilityEnabled == true`)
- Cluster-level `labels` merged into `tags`

This ensures PostgreSQL FTS (`search_vector`) instantly matches queries such as `"ske"`, `"kubernetes"`, `"1.30"`, `"hibernated"`, `"PUBLIC_API_NO_ACL"`, machine types (e.g., `"g3i.4"`), or egress CIDRs.

### 3.4 Database Schema
- No new Flyway migration is required. The existing `stackit_resources` table, GIN index on `search_vector`, and partial B-Tree indexes (`V1.2.0__add_performance_btree_indexes.sql`) already support `"ske"` resources natively.

---

## 4. Non-Functional Requirements & Guardrails

### 4.1 Scheduling & Concurrency
- Annotate `SkeResourceScraper.scrape()` with:
  `@Scheduled(every = "${stackit.ske.schedule:1h}", delayed = "${stackit.ske.delay:5m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)`
- Include `private final AtomicBoolean isScraping = new AtomicBoolean(false);` guard to satisfy `ScraperSchedulingConfigurationTest`.
- A default `5m` delay continues the existing 30-second startup stagger (`0s` through `4m30s`) and ensures `NetworkVpcResourceScraper` (delayed `2m`) populates VPC records before SKE VPC cross-referencing runs.

### 4.2 Fault Isolation, Logging & Soft-Deletion Safety
- **Disabled / Unactivated Service:** When `StackitConstants.isServiceDisabled(e)` is `true` (HTTP 404, `"not enabled"`, `"project.not_found"`), log at `INFO` (`SKE service disabled in project ... / region ...`), do **not** record a failure in `AccessIssueRegistry`, and allow `softDeleteMissing` to clean up any stale records.
- **Permission Denials:** When `StackitConstants.isPermissionIssue(e)` is `true` (HTTP 401/403 not classified as disabled), log at `WARN`, record failure in `AccessIssueRegistry` under `StackitConstants.RESOURCE_TYPE_SKE`, set `context.succeeded = false`, and **skip** `softDeleteMissing` for that project.
- **Transient / Upstream Errors (HTTP 5xx, network timeout, `IOException`):** Log at `ERROR`, set `context.succeeded = false`, and **skip** `softDeleteMissing` for that project so transient errors never falsely soft-delete live clusters.
- **Catch Block Logging Rule:** Catch blocks MUST log at `WARN` or `ERROR` (never `INFO`, except for explicitly identified disabled/unactivated services).

### 4.3 Code Quality & Complexity
- All methods across `SkeApiClient`, `SkeResourceMapper`, and `SkeResourceScraper` MUST maintain a Cognitive Complexity strictly `< 15` (SonarLint `java:S3776`) by decomposing extraction, security evaluation, regional scraping, VPC lookup, and error handling into focused private helpers.

---

## 5. Frontend UI & UX Specification

### 5.1 Type Formatting & Facet Navigation
- Map `"ske"`, `"kubernetes"`, `"k8s"`, `"cluster"`, `"clusters"` → `"Kubernetes Clusters"` in both `StackitResourceService.formatTypeLabel` and `App.formatTypeLabel`.
- SKE clusters automatically appear in the `By Resource Type` aggregation panel with two-way URL deep-linking (`?type=Kubernetes+Clusters`).
- Do **not** add a standalone type-only quick-filter button to the top quick-filter bar (per commit `08c9aea`, quick filters are reserved for security/hygiene filters and clickable sidebar facets handle type filtering).

### 5.2 Resource Card & Expandable Node Pools Inspector
- **Card Header Icon:** Render `<mat-icon *ngIf="isSkeCluster(res)" class="ske-icon text-orange">hub</mat-icon>` alongside the cluster name.
- **Contextual Header Badges (`mat-chip-set`):**
  - Kubernetes version badge: `K8s <kubernetesVersion>`
  - Node pools & capacity badge: `<nodepoolCount> Pools (<minNodesTotal>-<maxNodesTotal> Nodes)` (handling singular/plural cleanly)
  - Hibernation badge (when `hibernated === true`): `Hibernated`
  - API access posture badge: `Private (SNA)` when `controlPlaneAccessScope === 'SNA'`, `ACL Restricted` when `aclEnabled === true`, or warning badge `Public API (No ACL)` when exposed without ACL
  - Matched VPC badge (when `matchedVpcName` is present): `VPC: <matchedVpcName>`
- **Status Chip Styling:**
  - Treat `HEALTHY` alongside `ACTIVE` / `active` / `paid` with `.active-status`
  - Style `HIBERNATED` with a dedicated muted/indigo badge class
  - Style `UNHEALTHY` with a red/warning badge class
  - Preserve existing `.deleted-status` behavior when `res.deletedAt` is set
- **Metadata Grid Exclusions:** Exclude complex arrays (`nodepools`, `hibernationSchedules`, `securityFindings`) from the generic `metadata-grid` loop in `app.html`.
- **Expandable SKE Cluster Details Panel (`expandedSkeClusterIds` signal):**
  - Toggle button: `View Cluster Details (<nodepoolCount> Pools)` / `Hide Cluster Details`.
  - **Security Findings:** Reuse existing `.findings-section` / `.finding-chip` styles when `securityFindings` is non-empty.
  - **Node Pools Table:** Columns `Name`, `Machine Type`, `OS Image`, `Scaling (Min-Max)`, `Volume`, `Zones`, `CRI`.
  - **Operations & Network Summary:** Maintenance window & auto-update flags (`K8s Auto-Update`, `OS Auto-Update`, `Time Window`), Hibernation schedules, Egress CIDRs, Pod CIDRs, and Observability status.

### 5.3 Access Issues Matrix & Style Budget
- **Access Matrix:** Add `StackitConstants.RESOURCE_TYPE_SKE` to `AccessIssueRegistry.STANDARD_RESOURCE_TYPES` and `{ key: 'ske', label: 'SKE (K8s)' }` to `matrixResourceTypes` in `app.ts`.
- **Angular Style Budget Guardrail:**
  > [!WARNING]
  > `frontend/src/app/app.scss` is currently **30,918 bytes** against `angular.json`'s `anyComponentStyle` `maximumWarning` of `32kB` (`maximumError`: `48kB`). Reuse existing shared container, table, badge, and findings classes rather than duplicating CSS rules, and verify `npm run build` passes without style budget warnings.

---

## 6. Acceptance Criteria
1. `SkeApiClient` fetches SKE clusters from `/v2/projects/{projectId}/regions/{region}/clusters` across configured regions, supports optional detail lookup, handles `items`/`clusters`/bare-array envelopes, and never calls `/credentials` or `/kubeconfig`.
2. Exhaustive pagination in `SkeApiClient.listClusters` retrieves all clusters across cursor/token (`nextPageId`/`nextPageToken`/`nextCursor`/`cursor`), page-number (`totalPages`), count-fallback (`count`/`totalItems`/`pagination.totalRows`), and offset/limit paging styles, enforces deduplication, repeated-cursor, ignored-page, and `MAX_PAGES = 10_000` guards, and signals truncation so `softDeleteMissing` is safely skipped if paging is cut short.
3. `SkeResourceMapper` deterministically maps SKE clusters into `StackitEntity` with region-prefixed `resourceId`, normalized status, node pool rollups, security posture findings, and FTS tags.
4. `SkeResourceScraper` iterates **all** projects returned by `StackitProjectDiscoveryService.discoverProjects()` (with per-project fault isolation) and **all** regions returned by `StackitSdkConfig.getRegions()` (supporting arbitrary regions such as `eu01`, `eu02`, `eu03` and preserving healthy-region results on mixed regional outcomes).
5. `SkeResourceScraper` runs on a staggered schedule (`5m` delay, `1h` interval) with `AtomicBoolean` concurrency guard, enriches `matchedVpcName`, records outcomes in `AccessIssueRegistry`, handles disabled services at `INFO`, and skips `softDeleteMissing` on permission denials, transient errors, or truncated paging.
6. PostgreSQL FTS search queries (`"ske"`, `"kubernetes"`, K8s versions, machine types, egress CIDRs, security findings) return matching SKE clusters and include `"Kubernetes Clusters"` in `typeAggregations`.
7. Angular frontend displays SKE cluster cards, badges, expandable node pools & security findings inspector, and the `SKE (K8s)` column in the Access Issues matrix while staying within production build budgets.
8. All backend tests (`./mvnw test`), frontend unit tests (`npm test -- --watch=false`), and production frontend build (`npm run build`) succeed with zero failures.
