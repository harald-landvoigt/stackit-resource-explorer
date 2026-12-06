# Implementation Plan: SKE (Kubernetes) Resource Scraper

## Overview
Implement end-to-end discovery, security posture auditing, PostgreSQL FTS indexing, Access Issues tracking, and Angular UI presentation for **STACKIT Kubernetes Engine (SKE)** clusters across accessible projects and configured regions (`eu01`, `eu02`).

> [!NOTE]
> Track specification: [spec.md](./spec.md)

---

- [x] **Phase 1: Core Constants, Configuration & DTOs**
  - [x] Update `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/config/StackitConstants.java`:
    - Add `DEFAULT_SKE_API_URL = "https://ske.api.stackit.cloud"`
    - Add `SKE_CLUSTERS_PATH_TEMPLATE = "/v2/projects/%s/regions/%s/clusters"`
    - Add `SKE_CLUSTER_DETAIL_PATH_TEMPLATE = "/v2/projects/%s/regions/%s/clusters/%s"`
    - Add `RESOURCE_TYPE_SKE = "ske"`
    - Add `formatSkeClustersPath(projectId, region)`, `formatSkeClusterDetailPath(projectId, region, clusterName)`, and `formatSkeClustersUrl(baseUrl, projectId, region)` helper methods
  - [x] Update `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/config/StackitSdkConfig.java`:
    - Add `@ConfigProperty(name = "stackit.ske.api-url", defaultValue = StackitConstants.DEFAULT_SKE_API_URL) String skeApiUrl;`
    - Add `public String getSkeApiUrl()`
    - Add `@Produces @Singleton public SkeApiClient skeApiClient(OkHttpClient httpClient, CoreConfiguration config)` using `resilientKeyFlowAuthenticator(config)`
  - [x] Update `backend/src/main/resources/application.properties`:
    - Add `stackit.ske.schedule=1h` and `stackit.ske.delay=5m`
    - Add commented `# stackit.ske.api-url=https://ske.api.stackit.cloud`
  - [x] Update `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/access/AccessIssueRegistry.java`:
    - Add `StackitConstants.RESOURCE_TYPE_SKE` to `STANDARD_RESOURCE_TYPES`
  - [x] Update `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/StackitResourceService.java`:
    - Map `"ske"`, `"kubernetes"`, `"k8s"`, `"cluster"`, `"clusters"` → `"Kubernetes Clusters"` in `formatTypeLabel(String type)`
  - [x] Create DTOs under `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/ske/`:
    - `SkeNodepoolDto.java`: `name`, `machineType`, `osName`, `osVersion`, `minimum`, `maximum`, `maxSurge`, `maxUnavailable`, `volumeType`, `volumeSize`, `availabilityZones`, `cri`, `allowSystemComponents`, `labels`, `taints`
    - `SkeClusterResourceDto.java`: `@NotBlank name`, `clusterId`, `status`, `rawAggregatedStatus`, `hibernated`, `kubernetesVersion`, `allowPrivilegedContainers`, `nodepoolCount`, `minNodesTotal`, `maxNodesTotal`, `availabilityZones`, `nodepools`, `autoUpdateKubernetes`, `autoUpdateMachineImage`, `maintenanceStart`, `maintenanceEnd`, `hibernationSchedules`, `aclEnabled`, `allowedCidrs`, `observabilityEnabled`, `observabilityInstanceId`, `dnsEnabled`, `dnsZones`, `networkId`, `matchedVpcName`, `controlPlaneAccessScope`, `egressAddressRanges`, `podAddressRanges`, `creationTime`, `statusError`, `labels`, `securityFindings`
  - [x] Update `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/config/StackitConstantsTest.java` and `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/StackitResourceServiceTest.java` to verify SKE URL templates, `RESOURCE_TYPE_SKE`, and `formatTypeLabel` mappings

- [x] **Phase 2: Resilient SKE v2 API Client (`SkeApiClient`)**
  - [x] Verify the live SKE v2 OpenAPI specification (`services/ske/v2`) for any official `ListClusters` pagination query parameter names and whether a `GET /v2/regions` region-discovery endpoint is exposed
  - [x] Create `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeApiClient.java`:
    - Support constructors matching `DnsApiClient` / `DatabaseApiClient` (`OkHttpClient`, optional `ResilientKeyFlowAuthenticator`, `apiUrl`, `ObjectMapper`)
    - Implement `listClusters(String projectId, String region)` targeting `/v2/projects/{projectId}/regions/{region}/clusters` with no speculative query parameters on the initial request so unpaged SKE v2 endpoints succeed cleanly
    - Defensively extract cluster maps from `items` (primary SKE v2 schema), `clusters` (fallback), or bare JSON array `[...]`
    - Support exhaustive multi-style pagination whenever response metadata indicates more pages:
      - Cursor/token paging (`nextPageId`, `nextPageToken`, `nextCursor`, `cursor` — top-level or nested under `pagination`), forwarding the matching query param (`pageId` / `pageToken` / `cursor`) with a `seenCursors` loop guard
      - Page-number paging (`totalPages` / `pagination.totalPages`) and count-based fallback (`count` / `totalItems` / `pagination.totalRows` > collected items), forwarding `page` and `pageSize`/`size` (default `100`, respecting server-echoed page sizes)
      - Offset/limit paging (`nextOffset` or `limit` + `total`/`count`), advancing `offset += pageItems.size()` until short/empty page or total reached
    - Enforce loop and completeness safety guards: deduplicate clusters via `seenClusterKeys` (`name`, falling back to `id`), stop cleanly on ignored-page duplicates (`page > 1` with `0` new keys), cap at `MAX_PAGES = 10_000`, and signal an incomplete/truncated scrape (never returning partial results silently) so `softDeleteMissing` is skipped if paging aborts early on `MAX_PAGES` or a repeated cursor
    - Implement `getCluster(String projectId, String region, String clusterName)` using `HttpUrl.Builder.addPathSegment(...)` for safe URL encoding
    - Enforce read-only scope: never invoke `/credentials`, `/kubeconfig`, or `/rotate-credentials`
  - [x] Create `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeApiClientTest.java` testing:
    - Unpaged `{"items": [...]}` and fallback `{"clusters": [...]}` / `[...]` responses
    - Cursor/token multi-page retrieval (`nextPageToken` / `nextPageId` / `nextCursor`) and repeated-cursor loop guard (signaling truncation)
    - Page-number multi-page retrieval (`totalPages` / `pagination.totalPages`)
    - Count-fallback multi-page retrieval (`count` / `totalItems` / `pagination.totalRows`)
    - Offset/limit multi-page retrieval
    - Ignored-page guard (same items returned on page 2 yields deduplicated list without infinite loop)
    - `MAX_PAGES` safety cap signaling an incomplete/truncated scrape
    - `getCluster(...)` URL path construction and special characters
    - HTTP 404, 401/403, 500 error propagation and argument validation

- [x] **Phase 3: Mapper & Security Posture Evaluator (`SkeResourceMapper`)**
  - [x] Create `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeResourceMapper.java`:
    - Implement `mapToDto(Map<String, Object> json)`, `mapToEntity(SkeClusterResourceDto dto, String projectId, String region)`, and `mapToEntity(Map<String, Object> json, String projectId, String region)`
    - Normalize `region` via `StackitConstants.normalizeRegion(region)`
    - Set `resourceId` to `effectiveRegion + "/" + clusterName` and deterministic `id` via `UUID.nameUUIDFromBytes((projectId + "/" + effectiveRegion + "/" + clusterName).getBytes(StandardCharsets.UTF_8))`
    - Normalize `status` from `status.aggregated` (strip `STATE_` prefix; fallback `UNKNOWN`)
    - Compute node pool rollups (`nodepoolCount`, `minNodesTotal`, `maxNodesTotal`, distinct `availabilityZones`)
    - Extract maintenance, hibernation schedules, extensions (`acl`, `observability`/`argus`, `dns`), and network/egress/pod CIDR ranges
    - Evaluate security findings (`PUBLIC_API_NO_ACL`, `ACL_ALLOW_ALL_CIDR`, `PRIVILEGED_CONTAINERS_ENABLED`, `K8S_AUTO_UPDATE_DISABLED`, `OS_AUTO_UPDATE_DISABLED`)
    - Populate searchable `tags` (`platform=kubernetes`, `k8s-version`, `nodepools`, `nodes-range`, `hibernated`, `acl-enabled`, `access-scope`, `auto-update-k8s`, `auto-update-os`, `observability`, plus cluster labels) and structured `data` JSON payload (including `status`)
    - Keep Cognitive Complexity strictly `< 15` across all helper methods
  - [x] Create `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeResourceMapperTest.java` covering healthy, hibernated, private `SNA`, public un-ACL'd, `0.0.0.0/0` ACL, privileged containers, disabled auto-updates, multi-region deterministic IDs, and null/partial payloads

- [x] **Phase 4: Scheduled Scraper, VPC Cross-Referencing & Integration Mocks**
  - [x] Create `backend/src/main/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeResourceScraper.java`:
    - Annotate `@ApplicationScoped`, `@Slf4j`, and `scrape()` with `@Scheduled(every = "${stackit.ske.schedule:1h}", delayed = "${stackit.ske.delay:5m}", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)` and `private final AtomicBoolean isScraping = new AtomicBoolean(false);`
    - Iterate **all** accessible projects returned by `StackitProjectDiscoveryService.discoverProjects()` (which traverses the full organization and folder tree with clamped-limit paging), isolating errors per project and logging a `WARN` if any project has a null `projectId`
    - Iterate **all** configured regions returned by `sdkConfig.getRegions()` (fallback `StackitConstants.DEFAULT_REGIONS`; never hardcoded — automatically supports `eu01`, `eu02`, and any future regions in `STACKIT_REGIONS`; optionally union with live region discovery if `GET /v2/regions` exists in SKE v2)
    - Always scrape all configured regions for a project and persist clusters from healthy regions even if another region in the same project fails
    - Query active `network-vpc` entities for each project via `StackitResourceRepository` to resolve `matchedVpcName` from `networkId`
    - Validate DTO/entity with Jakarta `Validator`, persist via `repository.persistOrUpdate(entity)`, and track `currentResourceIds` (`region + "/" + name`)
    - Classify errors via `StackitConstants.isServiceDisabled(e)` (`INFO` log, does not block `softDeleteMissing`) vs `StackitConstants.isPermissionIssue(e)` (`WARN` log, records failure in `AccessIssueRegistry` under `StackitConstants.RESOURCE_TYPE_SKE`, sets `context.succeeded = false`) vs transient/5xx/truncation errors (`ERROR` log, sets `context.succeeded = false`)
    - Call `repository.softDeleteMissing(StackitConstants.RESOURCE_TYPE_SKE, projectIdStr, currentResourceIds)` **only** when `context.succeeded == true` (i.e., all regions succeeded or reported disabled service, and no paging loop was truncated)
    - Log summary counts of discovered projects and cataloged clusters across all projects/regions; keep Cognitive Complexity `< 15` across all methods
  - [x] Update shared test infrastructure and cross-cutting tests:
    - Update `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/StackitSdkMockProducer.java`: add `@Produces @Singleton public SkeApiClient skeApiClient(...)` and mock `/clusters` responses in the `OkHttpClient` interceptor
    - Update `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/ScraperSchedulingConfigurationTest.java`: add `SkeResourceScraper.class` to `@ValueSource`
    - Update `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/access/ScraperAccessIssueTrackingTest.java`: inject `SkeResourceScraper`, call `skeScraper.scrape()`, and assert `AccessStatus.ACCESSIBLE` for `"ske"`
    - Update `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/ResourceScrapersTest.java`: add `testSkeScrape()`
  - [x] Create `backend/src/test/java/com/landvoigtit/stackit/resourceexplorer/ske/SkeResourceScraperTest.java` verifying:
    - Multiple projects discovered and scraped (with an error in Project A isolated so Project B still succeeds)
    - All configured regions scraped including a custom 3rd region (e.g., `eu01`, `eu02`, `eu03`) and same-name multi-region isolation
    - Mixed regional outcomes: `eu01` succeeds + `eu02` HTTP 404 disabled → persists `eu01` clusters and runs `softDeleteMissing`; `eu01` succeeds + `eu02` HTTP 403 or 500 → persists `eu01` clusters and **skips** `softDeleteMissing`
    - Truncated/aborted multi-page listing skips `softDeleteMissing` to protect unscraped live clusters
    - VPC cross-referencing (`matchedVpcName`)
    - Overlapping scrape skip via `isScraping` guard
    - HTTP 401/403 permission denial recording in `AccessIssueRegistry`

- [x] **Phase 5: Frontend UI, Expandable Node Pools Inspector & Matrix Integration**
  - [x] Update `frontend/src/app/models/resource.model.ts`:
    - Add `SkeNodepool`, `SkeHibernationSchedule`, and `SkeClusterResourceData` interfaces
  - [x] Update `frontend/src/app/app.ts`:
    - Add `{ key: 'ske', label: 'SKE (K8s)' }` to `matrixResourceTypes`
    - Map `'ske'`, `'kubernetes'`, `'k8s'`, `'cluster'`, `'clusters'` → `'Kubernetes Clusters'` in `formatTypeLabel(type: string)`
    - Add `expandedSkeClusterIds = signal<Set<string>>(new Set())` and helper methods (`isSkeCluster`, `getSkeClusterData`, `toggleSkeDetails`, `isSkeExpanded`, `getSkeNodepools`, `hasSkeSecurityFindings`, `isSkePublicWithoutAcl`, etc.)
  - [x] Update `frontend/src/app/app.html`:
    - Render `<mat-icon *ngIf="isSkeCluster(res)" class="ske-icon text-orange">hub</mat-icon>` in the card header
    - Render SKE contextual badges (`K8s <version>`, `<N> Pools (<min>-<max> Nodes)`, `Hibernated`, API posture `Private (SNA)` / `ACL Restricted` / `Public API (No ACL)`, `VPC: <matchedVpcName>`)
    - Add status chip handling for `HEALTHY`, `HIBERNATED`, and `UNHEALTHY` alongside `DELETED`
    - Exclude `nodepools`, `hibernationSchedules`, and `securityFindings` from the generic `metadata-grid` loop
    - Add the expandable SKE Details panel showing Security Findings (reusing `.findings-section` / `.finding-chip`), Node Pools table, and Maintenance / Hibernation / Network summary rows
  - [x] Update `frontend/src/app/app.scss`:
    - Add lean SKE chip/status styles reusing existing expandable container, table, and findings styles so `app.scss` stays under `angular.json`'s `32kB` `anyComponentStyle` `maximumWarning` budget
  - [x] Update `frontend/src/app/app.spec.ts`:
    - Add unit tests for `formatTypeLabel('ske')`, `isSkeCluster`, `getSkeClusterData`, status badges, security warning chips, expandable node pools inspector toggle/table rendering, and `SKE (K8s)` column in the Access Issues matrix

- [x] **Phase 6: Docker Configuration, Documentation & End-to-End Verification**
  - [x] Update `docker/docker-compose.yml`:
    - Add `STACKIT_SKE_SCHEDULE=1h` and `STACKIT_SKE_DELAY=${STACKIT_SKE_DELAY:-5m}` to the `backend` service environment
  - [x] Update documentation:
    - `README.md`: move SKE out of *What's Missing / Planned Roadmap* into supported features, add SKE IAM roles/permissions (`ske.cluster.list`, `ske.cluster.get`, `ske.version.list`) and update the Custom Scraper Role permissions list & count, and document `stackit.ske.*` / `STACKIT_SKE_*` env vars
    - `backend/README.md`: add `SkeResourceScraper` to the Scheduled Scraper Services table, document SKE scraper details, add an explicit SKE entry to the **Pagination & Scrape Completeness** table (alongside Resource Manager, ALB, DNS, and Managed Databases), and document `stackit.ske.*` configuration properties
    - `conductor/product.md`: add SKE to Core Features, UI badges/expandable inspector, Access Issues matrix (`ske`), and Custom Scraper Role permission count
  - [x] Update `conductor/tracks.md`: mark `[x] **Track: SKE (Kubernetes) Resource Scraper**` upon completion
  - [x] Run verification suite:
    - Backend compile & unit tests (`./mvnw test-compile` + all 34 non-`@QuarkusTest` unit test classes): `197` tests passed (`0` failures, `0` errors)
    - Frontend unit tests: `cd frontend && npm test -- --watch=false` → `93` tests passed across `2` test files
    - Frontend production build: `cd frontend && npm run build` → succeeded cleanly with zero `anyComponentStyle` budget warnings/errors
    - [ ] Full `@QuarkusTest` integration suite (`cd backend && ./mvnw test`): requires Docker / Testcontainers PostgreSQL Dev Services (not available in this container)

---

## Pitfalls & Guardrails
1. **Multi-Region Cluster Name Collisions:** Two SKE clusters with the same name in different regions (e.g., `eu01/app` and `eu02/app`) within the same project WILL collide in `StackitResourceRepository.persistOrUpdate` duplicate pruning (`type, projectId, resourceId`) and `softDeleteMissing` if `resourceId` is set to just `clusterName`. Always use `effectiveRegion + "/" + clusterName` as `resourceId` and `projectId + "/" + effectiveRegion + "/" + clusterName` for the deterministic UUID.
2. **Safe Soft-Deletion on Transient Errors & Truncated Paging:** Never call `repository.softDeleteMissing(...)` when any configured region failed with HTTP 401/403, HTTP 5xx, an `IOException`, or a truncated/aborted paging loop (e.g., hitting `MAX_PAGES` or a repeated cursor). Only `StackitConstants.isServiceDisabled(e)` (HTTP 404 / service not enabled) may leave `context.succeeded = true` while returning no clusters.
3. **Frontend Component Style Budget (`32kB` Warning):** `frontend/src/app/app.scss` is already ~`30.9 kB`, just ~`1.1 kB` below `angular.json`'s `anyComponentStyle` `maximumWarning: "32kB"` (`maximumError: "48kB"`). Reuse existing `.findings-section`, `.records-table`, `.active-status`, and badge utility patterns to avoid triggering build warnings.
4. **Read-Only Security Boundary:** Never invoke SKE `/credentials`, `/kubeconfig`, or `/rotate-credentials` endpoints; never fetch or persist kubeconfigs, client certificates, or bearer tokens.
5. **Gitignored `conductor/` Directory:** `conductor/` is listed in `.gitignore`. If you want to commit the track files under `conductor/tracks/ske_resource_scraper_20260929/`, stage them explicitly with `git add -f`.
