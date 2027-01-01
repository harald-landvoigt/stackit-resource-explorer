# STACKIT Resource Explorer - Frontend

The frontend is a responsive, high-performance web dashboard built with **Angular 21** and **Angular Material**, designed with a custom black-and-deep-orange theme matching the Landvoigt IT / STACKIT brand identity.

It provides real-time exploration, multi-attribute filtering, type aggregations, and calendar-month cost tracking for cloud resources discovered across the STACKIT hyperscaler environment.

---

## Features & UI Layout

### 1. Header Banner & Branding
- Persistent top toolbar displaying the platform branding **StackIT Resource Explorer**.
- **Branded Favicon**: Modern SVG and high-resolution multi-size ICO favicon custom-designed with the STACKIT black-and-orange motif.
- **Attribution Link**: `by landvoigt-it.com` hyperlink directly before the cloud icon, opening Landvoigt IT in a new window.
- **Authenticated User Pill & Sign Out**: When `authService.isAuthEnabled() && authService.isAuthenticated()`, displays the signed-in user identity (name/email) and a **Sign Out** button that calls `POST /auth/logout`.
- **OIDC Login Gate (`LoginComponent`)**: When OIDC is enabled and unauthenticated (`authService.requiresLogin()`), renders a centered sign-in card redirecting to `/auth/login?returnTo=...` (plus a session-expired notice after `401` / `499` responses).
- **Dismissible Error Banner**: Sits directly beneath the header; dynamically renders backend error messages or connectivity failures (HTTP status 0) and can be dismissed manually or clears upon successful requests.

### 2. Segmented Navigation Bar (Tabs)
The top navigation uses a custom segmented pill-style container (`mat-tab-group`) engineered for high contrast, rapid visual recognition, and responsive layout:
- **Resource Explorer**:
  - Contextual `layers` Material icon.
  - Dynamic count badge displaying the exact total inventory count (`totalCount`) in real time, even when display items are capped.
  - Active state highlighted with a warm orange gradient (`rgba(255, 111, 0, 0.18)`), glowing border, and bright orange text (`#ff9233`).
- **Billing Summary**:
  - Contextual `receipt_long` Material icon.
  - Dynamic count badge displaying the number of cost items for the current calendar month.
  - High-contrast inactive text (`#e2e8f0`) with hover brightness transitions.
- **Access Issues**:
  - Contextual `security` Material icon.
  - Dynamic warning count badge (`.access-badge-warn`) displaying the number of active permission issues when non-zero.
- **Mobile-Adaptive**: Smooth horizontal scrolling and auto-adjusted padding on smaller viewports (`<= 600px`).

### 3. Resource Explorer Tab
- **Real-Time Search Bar**: Full-text searching across resource name, type, region, status, tags, and data attributes via PostgreSQL FTS. Also resolves human-readable project names (e.g. `prod-platform`) directly to project IDs.
- **Search & Filter Deep-Linking (`/?q=...&type=...&tab=...`)**:
  - **Shareable State URLs**: Search queries (`q`), sidebar aggregation facets (`type`, `project`, `region`, `status`), active tab (`tab=billing`, `tab=access`), and Access Issues filters (`aq`, `amode`) synchronize with browser URL query parameters in real time.
  - **Copy Share Link Button**: Instant one-click **Share** button (`.share-link-button`) situated beside the Search button (and in the Access Issues control bar) that copies the full deep-linked URL to the clipboard with animated green confirmation (`Copied!`).
  - **Full Browser History Support**: Browser Back and Forward buttons seamlessly restore previous search queries, facet filters, and view states via `popstate` event handling.
- **High-Value Security & FinOps Quick Filters**: Fast toggle filter buttons directly below the search input:
  - **Token Flow (Red)**: Filters service accounts and members utilizing deprecated static API tokens (`"Token Flow"`). Styled with `.tokenflow-filter-btn` and red warning accent (`#ef4444`).
  - **Key Flow (Orange)**: Filters service accounts utilizing modern asymmetric RSA key pairs (`"Key Flow"`). Styled with `.keyflow-filter-btn` and deep orange key accent (`#ff6f00`).
  - **Public Buckets (Rose)**: Filters publicly accessible S3 storage buckets (`"is-public: true"`). Styled with `.public-filter-btn` and rose accent (`#f43f5e`).
  - **Unattached Disks (Amber)**: Filters unattached / orphan VM block storage disks (`"unattached vmdisks"`). Styled with `.unattached-filter-btn` and amber accent (`#f59e0b`).
  - **Unattached IPs (Purple)**: Filters unattached / floating public IP allocations (`"unattached public-ip"`). Styled with `.unattached-ip-filter-btn` and purple accent (`#c084fc`).
  - All quick filter buttons toggle on/off with a single click and combine seamlessly with search queries and facet filters.
- **Interactive Multi-Dimensional Facet Filters**:
  - Clicking any aggregation chip in the left-hand breakdown cards (**Type**, **Project**, **Region**, or **State**) instantly filters the discovered resources list.
  - Active facet filters are displayed in a prominent bar above the resource list as removable chips (`Type: ...`, `Project: ...`, `Region: ...`, `State: ...`) alongside a **Clear all** button.
  - Allows rapid drill-down without manual typing.
- **Summary Aggregations Card (Left Column)**: Stacked sections displaying exact backend-computed breakdowns across the full dataset. Features a responsive height constraint (`max-height: 70vh` on desktop, `45vh` on mobile) with a custom orange scrollbar matching the resource explorer:
  - **By Resource Type**: Interactive counts for *VMs*, *Public IPs*, *Buckets*, *VM Disks*, *Databases*, *DNS Zones*, *DNS Record Sets*, *Kubernetes Clusters*, *VPCs*, *Load Balancers*, *Invoices*, *IAM Policies*.
  - **By Project**: Interactive counts partitioned per STACKIT project (e.g. *prod-platform*, *staging-apps*, or *Global / No Project*) with project IDs resolved to human-readable names.
  - **By Region**: Normalized canonical regions displayed with country labels: `eu01 (Germany)`, `eu02 (Austria)`, and `global`.
  - **By State**: Interactive counts by status and lifecycle (*ACTIVE*, *RUNNING*, *AVAILABLE*, *Ready*, *HEALTHY*, *HIBERNATED*, *UNHEALTHY*, and *DELETED* with red accent).
- **Discovered Resources Card (Right Column)**: Scrollable list of resource cards capped at 100 elements for optimal browser performance, showing `"Showing X of Y items"` subtitle when capped:
  - **Disk Attachment Badges**: VM disks render color-coded attachment chips:
    - 🟡 **`[Unattached]`** (`.unattached-badge`): Warning badge for orphan/idle disks.
    - 🟢 **`[Attached: <serverName>]`** (`.attached-badge`): Safe green badge displaying the parent VM name.
    - 🔵 **`[Boot Disk]`** (`.boot-badge`): Blue badge designating root operating system boot volumes.
  - **Database Badges**: Managed databases render engine-specific badges:
    - 🗄️ **`[<Engine> <Version>]`** (`.database-engine-badge` with dynamic icons for PostgreSQL, MongoDB, OpenSearch, MariaDB, SQL Server, and Key-Value Store / Valkey).
    - ⚡ **`[<flavor>]`** (`.database-flavor-badge`): Sizing flavor or CPU/RAM specification.
    - 💾 **`[<storage> GB]`** (`.database-storage-badge`): Provisioned storage capacity.
    - 🔄 **`[<replicas> Nodes]`** (`.database-replicas-badge`): High-availability replica count (when > 1).
  - **Public IP Badges**: Public IPs render dedicated color-coded chips:
    - 🟢 **`[Attached: <serverName>]`** (`.attached-badge`, or `[Attached]` when `serverName` is absent): Green badge indicating binding to a VM or network interface.
    - 🟡 **`[Unattached]`** (`.unattached-badge`): Warning badge identifying idle/floating IP allocations.
  - **S3 Access Key Badges**: Persistent S3 access keys render color-coded identity chips:
    - 🔷 **`[S3 Key: <groupName>]`** (`.s3key-badge`): Sky-blue badge showing the parent credentials group.
    - 🔴 **`[EXPIRED]`** (`.expired-badge`): Warning badge for expired access keys.
  - **Kubernetes (SKE) Cluster Badges & Inspector**: SKE clusters render cluster posture chips and an expandable details panel:
    - ☸️ **`[K8s <version>]`** (`.ske-version-badge`): Kubernetes control plane version.
    - 🧩 **`[<N> Pools (<min>-<max> Nodes)]`** (`.ske-nodes-badge`): Node pool count and autoscaling bounds summary.
    - 🌙 **`[Hibernated]`** (`.ske-hibernated-badge`): Highlighted when the cluster is currently hibernated.
    - 🔒 **`[Private (SNA)]`** / **`[ACL Restricted]`** (`.private-badge`) vs 🔴 **`[ACL Allow-All]`** / **`[Public API (No ACL)]`** (`.public-badge`): API server network exposure posture (`[ACL Allow-All]` highlights ACLs containing `0.0.0.0/0` or `::/0` or `ACL_ALLOW_ALL_CIDR`).
    - 🌐 **`[VPC: <vpcName>]`** (`.dns-zone-link-badge`): Matched VPC network resolved by `networkId`.
    - **Expandable SKE Inspector**: Displays Security Findings (`PUBLIC_API_NO_ACL`, `ACL_ALLOW_ALL_CIDR`, `PRIVILEGED_CONTAINERS_ENABLED`, `K8S_AUTO_UPDATE_DISABLED`, `OS_AUTO_UPDATE_DISABLED`), a full **Node Pools** table (name, machine type, OS image, min-max scaling, volume, availability zones, CRI), maintenance & auto-update settings, hibernation schedules, egress/pod CIDRs, and observability status (`Enabled` / `Disabled`).
  - **Storage Exposure Badges & Policy Viewer**: Object storage buckets display 🔴 **Public**, 🟢 **Private**, or 🟠 **UNKNOWN** badges, retention compliance badges, and an expandable viewer for bucket policies and ACL grantee tables.
  - **Deprecated Auth Warning Chip**: Prominent red/amber `Token Flow (Deprecated)` chip rendered in the card header for any service account or member relying on legacy static tokens.
  - **Status & Type Chips**: Visual status badges with green accents for active states. Soft-deleted resources render a prominent `DELETED` badge (`.deleted-status`) with a `delete_outline` icon, accompanied by a red card accent (`.deleted-card`).
  - **Resource UUID**: Always renders the primary database UUID (`res.id`).
  - **Resource ID**: Rendered when a distinct resource identifier exists that differs from the UUID (e.g., Object Storage bucket names or IAM service account emails).
  - **Region & Project ID**: Location details (including availability zone for VMs).
  - **Deleted At Timestamp**: Rendered in the detail grid whenever a resource has been soft-deleted (`res.deletedAt`).
  - **Highlighted Billing Details**: Highlighted amount and currency for billing items.
  - **Rich Metadata Grid**: Clean key-value grid excluding empty or null values; arrays (such as attached volume IDs, IP lists, or ACL CIDRs) are formatted as comma-separated values, and flat key-value objects (such as custom `labels` or database `options`) are formatted as readable `key=value, ...` strings via `formatMetaValue()`. Grid items enforce `min-width: 0` and `overflow-wrap: anywhere` so long hostnames or label lists wrap cleanly within their column without overlapping adjacent fields. For S3 access keys, clearly formats expiration details (`expires: "Never"` or formatted timestamp), credentials group URN, and HMAC key ID.
  - **Tags**: Rendered as stylized badge chips for quick visual inspection.

### 4. Billing Summary Tab
- **Cost Table**: Displays current calendar month costs (UTC) grouped by project and organization.
- **Strict Sorting & Highlighting**: The **Organization** summary is pinned to the very first row (styled with `.org-row` and persistent warm orange tint), followed by projects ordered descending by costs.
- Shows resource name, project ID, classification type (Project vs. Organization), and formatted cost in EUR.

### 5. Access Issues Tab
- **Access KPI Cards**: Live counters for Total Projects Checked, Affected Projects, and Total Access Issues.
- **Access Controls & Filter Bar**: Search input for filtering projects and resource types, a 1-click toggle for "Projects with Issues Only", an on-demand refresh button, and a **Share** deep-link button.
- **Project Access Matrix**: Real-time project-by-service permission matrix (`Compute`, `Storage`, `VM Disks`, `Load Balancers`, `VPCs`, `IAM`, `Billing`, `DNS Zones`, `Databases`, `SKE (K8s)`) with color-coded status badges:
  - 🟢 **`OK`** (`.status-accessible`): Service accessible and verified.
  - 🔴 **`DENIED`** (`.status-access-denied`): HTTP 401/403 or permission denied error.
  - 🟠 **`DISABLED`** (`.status-service-not-enabled`): Service not enabled for this project/region (explicit HTTP 403 "Service not enabled" or structured STACKIT HTTP 404 project-not-enabled payloads such as `project.not_found` for Object Storage v2 and `resource not found: project` for IaaS v2; bare/generic 404s are not classified as disabled — see [ADR-0003](../docs/adr/0003-access-status-service-not-enabled.md)); not counted as an access issue. The cell badge aggregates per-region results, so `DISABLED` is shown only when the service is disabled in all recorded regions; cells with mixed project/region outcomes additionally render per-region chips (`.matrix-region-chip`, e.g. `eu02: DISABLED`) and a tooltip with the full region breakdown.
  - ⚪ **`N/A`** (`.status-not-checked`): Service not yet checked.
- **Active Access Issues Diagnostic Table**: Granular error log inspector listing project, service type, region, HTTP status code (e.g. 403), and error details. Displays an all-clear green checkmark when zero issues exist.

---

## Design System & Styling

- **Theme Palette**:
  - Background: Pure Black (`#000000`)
  - Elevated Surfaces: `#101010`, `#121212`, `#1c1c1c`
  - Accent Color: Deep Orange (`#ff6f00` / `#ff851b`)
  - Text: High-contrast white (`#ffffff`) and soft silver (`#e2e8f0` / `#d6d6d6`)
- **Component Styling**: Angular Material components (`mat-toolbar`, `mat-card`, `mat-chips`, `mat-tab-group`, `mat-form-field`) customized via SCSS custom properties and targeted overrides. Features dedicated `.deprecated-chip` warning badges, `.unattached-badge`, `.attached-badge`, `.boot-badge`, `.database-engine-badge`, `.database-flavor-badge`, `.database-storage-badge`, `.database-replicas-badge`, `.s3key-badge`, `.expired-badge`, `.ske-version-badge`, `.ske-nodes-badge`, `.ske-hibernated-badge`, `.hibernated-status`, `.unhealthy-status`, `.tokenflow-filter-btn`, `.keyflow-filter-btn`, `.public-filter-btn`, `.unattached-filter-btn`, `.unattached-ip-filter-btn`, and `.org-row` high-visibility table row styling.
- **Performance Budgets**: Strictly meets Angular build budgets (`maximumWarning: 32kB`, `maximumError: 48kB` for component styles) with optimized SCSS structure and global tab navigation theme styles in `styles.scss`.

---

## Architecture & State Management

- **Angular Signals**: Modern reactive state management using Angular signals (`signal`, `computed`):
  - `resources`: Resource collection capped at 100 elements for fast rendering.
  - `totalCount`: Exact total matching count across the backend database.
  - `typeAggregations`: Signal storing exact category breakdown.
  - `projectAggregations`: Signal storing exact project breakdown.
  - `regionAggregations`: Signal storing exact cloud region breakdown.
  - `statusAggregations`: Signal storing exact state/lifecycle breakdown.
  - `selectedTypeFilter`, `selectedProjectFilter`, `selectedRegionFilter`, `selectedStatusFilter`: Signals tracking active multi-dimensional facet filters from the sidebar aggregations, combined in `hasActiveFacetFilters`.
  - `expandedPolicyIds`, `expandedDnsZoneIds`, `expandedSkeClusterIds`: Signals tracking expanded inspector panels for Object Storage buckets, DNS zones, and SKE clusters.
  - `billingSummary`: Current-month cost summaries.
  - `accessSummary`: Access Issues KPIs, Project × Resource Type permission matrix, and active issue records.
  - `errorMessage`: Active error message string, rendered in the header error banner.
  - `selectedIndex`: Active navigation tab index.
  - `searchString`: Input query string.
  - `filteredResources`: Computed signal deriving matching items from search terms and active facet filters.
- **High-Performance Change Detection & Template Rendering**:
  - `ChangeDetectionStrategy.OnPush`: Enforced on the root `AppComponent` to eliminate unnecessary re-renders.
  - Modern `@for (...; track ...)` Control Flow: Replaced all legacy `*ngFor` directives across resource lists, metadata grids, table rows, and badges with modern built-in `@for` loops and unique entity tracking keys (`res.id`, `issue.id`).
  - `WeakMap` & `Map` Helper Memoization: View helper functions memoize expensive lookups (`objectKeysCache` and `ipHistoryCache` via `WeakMap`, and `formattedPolicyCache` via `Map`) to avoid redundant object allocations and JSON formatting during change detection sweeps.
- **Authentication Layer**:
  - `AuthService` (`src/app/services/auth.service.ts`) manages reactive Angular Signals (`authStatus`, `authChecked`, `sessionExpired`, `isAuthEnabled`, `isAuthenticated`, `requiresLogin`, `currentUser`, `providerName`) backed by `GET /auth/me`, `GET /auth/login?returnTo=...`, and `POST /auth/logout`. It also enforces client-side inactivity auto-logout using `idleTimeoutSeconds` from `/auth/me` (default `1800`s, reset on user interaction, checked on tab visibility change, disabled when `0` / `null`).
  - `authInterceptor` (`src/app/interceptors/auth.interceptor.ts`) attaches `X-Requested-With: XMLHttpRequest` to API requests and notifies `AuthService.handleUnauthorized()` on HTTP `401` or `499` (Quarkus expired cookie status), transitioning cleanly back to `LoginComponent` (`src/app/auth/login.component.ts`).
- **Service Layer**: `ResourceService` encapsulates HTTP communication:
  - `GET /resources?q=...`: Retrieves `ResourceSearchResult` containing capped resources, `totalCount`, and all 4 aggregation arrays.
  - `GET /resources/billing-summary`: Retrieves aggregated calendar-month costs.
  - `GET /resources/access-issues`: Retrieves `AccessIssuesSummary`, Project × Resource Type matrix, and active permission issues.

---

## Development & Testing Commands

### Prerequisites
- Node.js 22+
- npm 11+

### Install Dependencies
```bash
npm install --legacy-peer-deps
```
*(Note: `--legacy-peer-deps` is used to prevent strict peer dependency conflicts with transient rolldown WASM packages).*

### Start Local Development Server
```bash
npm start
# or: ng serve
```
Runs at `http://localhost:4200/`. API calls to `/resources` and `/auth` are proxied to `http://localhost:8080` via `proxy.conf.json`.

### Run Unit Tests (Vitest)
Unit tests are powered by **Vitest** and Angular Testing Utilities covering the root `App` component, `ResourceService`, `AuthService`, `LoginComponent`, and `authInterceptor`:
```bash
npm test -- --watch=false
```

### Production Build
```bash
npm run build
```
Compiles and optimizes the output to `dist/frontend/browser/`.

---

## Docker Deployment

The frontend is packaged as a multi-stage Docker build:
1. **Build Stage**: Compiles the Angular production bundle using `node:22-alpine` with `npm ci --legacy-peer-deps`.
2. **Runtime Stage**: Serves the static assets via `nginx:alpine` on container port `80` (configured with `default_server`, `server_name _;`, and strict security headers) and reverse-proxies `/resources` and `/auth` requests to the Quarkus backend on `backend:8080` (with enlarged `16k`/`32k` proxy buffers and `X-Forwarded-Host` / `X-Forwarded-Proto` headers for OIDC split session cookies).
Exposed on host port `${FRONTEND_PORT:-8081}:80`.

---

## Contributing, Security & License

- **Contributing**: See [CONTRIBUTING.md](../CONTRIBUTING.md) for local setup, coding/budget standards, and PR guidelines.
- **Security**: Report vulnerabilities privately per [SECURITY.md](../SECURITY.md).
- **License**: Licensed under the **Apache License, Version 2.0** ([LICENSE](../LICENSE)).

---

## Maintainer & Contact

Developed and maintained by **[Landvoigt IT](https://www.landvoigt-it.com)**.
- **Website**: [https://www.landvoigt-it.com](https://www.landvoigt-it.com)
- **Email**: [harald@landvoigt-it.com](mailto:harald@landvoigt-it.com)

