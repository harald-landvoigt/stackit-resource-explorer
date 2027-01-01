# Features & Supported Resources

Detailed reference of discovery scrapers, security auditing, dashboard features, and integrations in **STACKIT Resource Explorer**. Return to the [project README](../README.md) for a high-level overview and quickstart.

---

## Discovery & Scraping Capabilities

- **Automatic Multi-Project Discovery**: Automatically discovers the parent organization and recursively traverses the entire folder hierarchy to crawl all nested projects using the STACKIT Resource Manager API.
- **Complete, Unlimited Scraping**: Every paged STACKIT API (Resource Manager, Application Load Balancer, DNS, Managed Databases, SKE) is followed to the last page, with loop guards against misbehaving cursors. This keeps soft-delete detection accurate, since resources missing from a scrape are marked as deleted. See [backend/README.md](../backend/README.md#pagination--scrape-completeness) for the per-API paging strategy.

### Compute (Virtual Machines & Public IP Auditing)

- Scrapes VM instances across all discovered projects and configured regions via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/servers`).
- Captures rich metadata: Availability Zone (mapped into region), power status (`RUNNING`, `SHUTOFF`), machine type/size, boot volume ID & termination policy, attached volume IDs, security groups, SSH keypair names, and IPv4/public IP addresses.
- **Public IP History & Auditing**: Maintains an append-only timeline of all public IP addresses that have ever been assigned to each VM (`publicIpHistory`), preserving exact first-seen and last-seen timestamps and active/historical status badges (`[Active (since <date>)]` vs. `[Historical (<firstSeen> – <lastSeen>)]`). All historical IPs remain indexed in PostgreSQL full-text search and survive VM IP rotations and soft-deletion.
- Automatically parses server labels and maps them to resource tags.

### Storage

- **Object Storage & S3 Security Analysis**: Catalogs buckets and regional endpoints. Uses dynamic Just-In-Time (JIT) S3 access credentials to inspect bucket ACLs, raw bucket policy JSON, and compliance locks (Object Lock & retention periods). Evaluates public exposure risks, applying status badges: 🔴 **Public** (with exposure method), 🟢 **Private**, or 🟠 **UNKNOWN** (when ACL data is unreadable or JIT access is forbidden). Provides an expandable policy and ACL viewer in the UI.
- **VM Disks (Block Storage & Attachment Tracking)**: Catalogs persistent block storage volumes via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/volumes`), capturing volume size, status, performance class, source, and server attachments. Cross-references active compute instances in the project to reliably detect attached servers (including deallocated/shelved servers where Cinder reports `volume.getServerId() == null`) and resolve parent server names. Accurately identifies idle/orphan volumes with `attached: false` and `attachmentStatus: "UNATTACHED"`, indexed in PostgreSQL for instant full-text discovery.

### Networking

- **Virtual Private Clouds (VPC)**: Catalogs network VPC topologies via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/networks`), capturing prefixes, gateway routing, and labels.
- **Load Balancers**: Catalogs application load balancers, listeners, and target pools via the STACKIT Application Load Balancer API, following `nextPageId` cursors (`pageSize=1000`) so projects with more than one page of load balancers are scraped completely.
- **Public IPs (Attached & Unattached / Floating)**: Directly catalogs standalone public IP allocations across all projects and regions via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/public-ips`). Accurately distinguishes attached IPs from unattached/floating IPs (`attached: true|false`, `attachmentStatus: "ATTACHED"|"UNATTACHED"`), correlates network interfaces with compute VM instances to resolve parent server IDs and server names, and identifies unattached allocations across both `eu01` and `eu02`. Soft-deleted when released in STACKIT.

### IAM & Authentication

Recursively catalogs identities, permissions, and authentication flows across all discovered projects:

- **Members (Access Control)**: Project-level role bindings for users, groups, and service accounts via the STACKIT Authorization API (`/v2/project/{projectId}/members`). Correlates project members to service accounts to inherit authentication scheme metadata.
- **Service Accounts (Defined Identities)**: Service accounts defined within each project via the STACKIT Service Account API (`/v2/projects/{projectId}/service-accounts`).
- **S3 Access Keys & Credentials Groups**: Catalogs persistent Object Storage S3 access keys and credentials groups across all configured regions (`eu01`, `eu02`), tracking key expiration (`ACTIVE` vs. `EXPIRED`), credentials groups, and HMAC key IDs while excluding transient audit keys (`resource-explorer-audit`). Fully supports non-expiring keys ("Never expires") mapped to `expires: "Never"` and status `ACTIVE`.
- **Authentication Scheme & Deprecation Detection**:
  - Distinguishes modern asymmetric RSA/ECDSA key pairs (`Key Flow (RSA_2048)`), human SSO (`OIDC / Enterprise SSO`), persistent S3 credentials (`S3 HMAC Key`), and platform-managed identities.
  - Detects and tags legacy static API secrets (`Token Flow (Deprecated)` - *"The legacy model where a long-lived, static API secret acted directly as a bearer token."*), exposing active token counts and expiration dates.

### DNS Zones & Record Sets

- Scrapes DNS zones (`/v1/projects/{projectId}/zones`) as `dns-zone` entities and all configured record sets (A, AAAA, CNAME, MX, TXT, etc.) as standalone `dns-record-set` entities with automated pagination.
- Automatically correlates record target IPs with cataloged Public IPs and VM instances, presenting contextual infrastructure link badges (`[VM: <serverName>]`, `[Public IP]`).
- Implements granular soft-deletion tracking (`deletedAt`) when record sets are removed from zones.

### Managed Databases

- Discovers and catalogs managed database instances across multiple STACKIT database engines:
  - **Regional Engines**: PostgreSQL Flex, SQL Server Flex, MongoDB Flex, MariaDB, OpenSearch, and Key-Value Store (Valkey) across configured regions (`eu01`, `eu02`). Redis has been deprecated on STACKIT and is excluded from scraping.
- Performs per-instance detail enrichment (including `/v2` + `/v3` endpoint merging for PostgreSQL Flex and SQL Server Flex) to capture engine type, sizing flavors (`flavor`, `cpu`, `memory`, `planId`), storage capacity (GB) and `storageClass`, replicas, version, backup schedules, connection endpoints (`host`, `port`), network access scope (`accessScope`), ACL IP allowlists (`network.acl`, `acl.items`, `parameters.sgw_acl`), custom `labels` (mapped to both resource tags and metadata), and Cloud Foundry / OSB attributes (`cfGuid`, `cfSpaceGuid`, `cfOrganizationGuid`, `dashboardUrl`, suppressing raw base64 `imageUrl` data).
- Emits real-time operational `INFO` logs detailing the target project ID, project name, region, and database engine type being scraped.
- Fault-tolerant design: explicitly disabled services (HTTP 403 "Service not enabled") are recorded as `SERVICE_NOT_ENABLED` and allow clean soft-deletion of decommissioned instances; permission restrictions (HTTP 401/403) are tracked in the Access Issue Registry, while unexpected failures (including generic HTTP 404 or 5xx responses) log at `WARN` and skip soft-deletion.

### SKE (STACKIT Kubernetes Engine)

- Discovers and catalogs Kubernetes clusters across all accessible projects and configured regions (`eu01`, `eu02`, etc.) via the SKE v2 API (`/v2/projects/{projectId}/regions/{region}/clusters`, plus optional detail lookup), using an unpaged initial request and following cursor/token, offset/limit, or page-number/count-fallback pagination (preserving the server's default page size unless echoed) with deduplication and loop/truncation guards (`softDeleteMissing` skipped on errors or truncated paging).
- Assigns region-prefixed `resourceId` values (`<region>/<clusterName>`) and deterministic UUIDs (`<projectId>/<region>/<clusterName>`), capturing normalized health states (`HEALTHY`, `HIBERNATED`, `UNHEALTHY`, `RECONCILING`, `CREATING`, `DELETING`, `HIBERNATING`, `WAKINGUP`, etc.), Kubernetes control-plane versions, node pool topologies and autoscaling rollups (`nodepoolCount`, `minNodesTotal`, `maxNodesTotal`, `availabilityZones`, machine types, OS images, volume types/sizes, CRI, labels/taints), maintenance windows, auto-update flags, hibernation schedules, egress/pod CIDRs, and extensions (`acl`, `observability`/`argus`, `dns`).
- Cross-references cluster VPC network IDs against active `network-vpc` entities (`matchedVpcName`), populates searchable FTS tags (`platform=kubernetes`, `k8s-version`, `nodepools`, `nodes-range`, `hibernated`, `acl-enabled`, `access-scope`, `auto-update-k8s`, `auto-update-os`, `observability`, plus cluster labels), and audits security posture (`PUBLIC_API_NO_ACL`, `ACL_ALLOW_ALL_CIDR`, `PRIVILEGED_CONTAINERS_ENABLED`, `K8S_AUTO_UPDATE_DISABLED`, `OS_AUTO_UPDATE_DISABLED`).
- Strictly read-only: never invokes `/credentials`, `/kubeconfig`, or `/rotate-credentials` endpoints.

### Cost & Consumption

Periodically queries the **STACKIT Cost API v3** (`https://cost.api.stackit.cloud/v3/costs/{customerAccountId}`) for the current calendar month in UTC:

- Catalogs expenses for each project (`billing`) and computes the aggregate organization total (`billing-org`).
- Automatically converts amounts from cents to EUR.
- Runs strictly on its scheduled interval with `AtomicBoolean` and `ConcurrentExecution.SKIP` guards; `GET /resources/billing-summary` serves a pure read-only database query to prevent DoS amplification.

---

## Interactive UI Dashboard

See [UI Preview](../README.md#ui-preview) for screenshots of the dashboard, quick filters, soft-delete tracking, and Project Access Matrix.

- **High-Value Security & FinOps Quick Filters**:
  - **Public Buckets (Rose)**: 1-click filter for publicly exposed storage buckets (`is-public: true`).
  - **Unattached Disks (Amber)**: 1-click filter for idle / orphan block storage disks (`"unattached vmdisks"`), enabling rapid identification of wasted storage spend.
  - **Unattached IPs (Purple)**: 1-click filter for idle / unattached floating public IPs (`"unattached public-ip"`), instantly isolating unassigned public IP addresses.
  - **Token Flow (Red)**: Filters service accounts and users utilizing deprecated static API tokens (`"Token Flow"`).
  - **Key Flow (Orange)**: Filters service accounts utilizing modern asymmetric RSA key pairs (`"Key Flow"`).
- **Search & Filter Deep-Linking (`/?q=...&type=...&tab=...`)**:
  - **Shareable State URLs**: Search queries (`q`), sidebar aggregation facets (`type`, `project`, `region`, `status`), active tab (`tab=billing`, `tab=access`), and Access Issues controls (`aq`, `amode`) automatically synchronize with browser URL parameters in real time.
  - **Copy Share Link Button**: Instant one-click **Share** button (`.share-link-button`) with animated clipboard feedback (`Copied!`) in both the Resource Explorer and Access Issues toolbars.
  - **Browser History Integration**: Full HTML5 History API integration (`popstate`) enabling browser Back/Forward navigation to seamlessly restore previous search queries and filter views.
- **Interactive Multi-Dimensional Facet Filters**:
  - Clicking any item in the left-hand aggregation columns (**Type**, **Project**, **Region**, or **State**) instantly filters the discovered resources list.
  - Active facets appear in a prominent filter bar above the search filters with removable chips (`Type: ...`, `Project: ...`, `Region: ...`, `State: ...`) and a **Clear all** button.
  - Facet filters combine seamlessly with the full-text search input and quick filter buttons.
- **Project Name Full-Text Search Resolution**:
  - Typing a human-readable project name (e.g. `prod-platform`) directly in the search bar resolves matching project IDs and returns all resources belonging to that project, in addition to matching direct resource attributes.
- **Resource Explorer**: Search and filter discovered resources in real time via PostgreSQL Full-Text Search. Returns results capped at 100 elements for ultra-fast rendering while displaying a `"Showing X of Y items"` indicator. Search queries are capped at 256 characters and up to 10 prefix tokens to protect database evaluation.
- **Resource Details, Badges & UUIDs**:
  - Displays the exact **Resource UUID** alongside any distinct human-readable **Resource ID** (such as bucket names or IAM accounts). Cleanly formats complex metadata (arrays of IPs/ACLs or flat key-value objects like `labels` and `options` as `key=value, ...`) with responsive text wrapping and excludes blank fields.
  - **Disk Attachment Badges**: VM disks display clear color-coded badges: 🟡 **`[Unattached]`** (amber warning for idle/orphan volumes), 🟢 **`[Attached: <serverName>]`** (green badge with parent VM name), and 🔵 **`[Boot Disk]`** (blue badge for OS root volumes).
  - **Database Badges**: Managed databases display engine-specific badges: 🗄️ **`[<Engine> <Version>]`** (PostgreSQL, MongoDB, OpenSearch, MariaDB, SQL Server, Key-Value Store / Valkey), ⚡ **`[<flavor>]`**, 💾 **`[<storage> GB]`**, and 🔄 **`[<replicas> Nodes]`** (when > 1).
  - **SKE (Kubernetes) Badges & Inspector**: Kubernetes clusters display **`[K8s <version>]`**, **`[<N> Pools (<min>-<max> Nodes)]`**, **`[Hibernated]`**, API access posture (**`[Private (SNA)]`** / **`[ACL Restricted]`** vs warning **`[ACL Allow-All]`** for `0.0.0.0/0` or `::/0` and **`[Public API (No ACL)]`**), and matched **`[VPC: <vpcName>]`** badges alongside an expandable inspector displaying Security Findings, Node Pools table, maintenance/auto-update settings, hibernation schedules, egress/pod CIDRs, and observability status.
  - **Public IP Badges**: Public IPs display dedicated badges: 🟢 **`[Attached: <serverName>]`** (or `[Attached]`) and 🟡 **`[Unattached]`** (for idle/floating public IPs).
  - **DNS Zone & Record Set Badges & Inspector**: DNS zones display **`[PRIMARY]`** / **`[SECONDARY]`**, **`[<N> Records]`**, **`[Public]`** / **`[Private]`**, and an expandable record sets table with `[VM: <serverName>]` / `[Public IP]` infrastructure matches; standalone `dns-record-set` cards display **`[<TYPE>]`**, **`[Zone: <zoneName>]`**, **`[<ttl>s]`**, and infrastructure match badges.
  - **S3 Access Key Badges**: Persistent S3 access keys display color-coded identity chips: 🔷 **`[S3 Key: <groupName>]`** (sky-blue badge with credentials group name) and 🔴 **`[EXPIRED]`** (red warning for expired keys).
  - **Soft-Deleted Resources & Lifecycle Tracking**: Decommissioned resources retain their discovery record with `deletedAt` timestamps. Soft-deleted resources are included in both unfiltered catalog views and text searches, styled with a red `.deleted-card` accent, a distinct `DELETED` status badge (`.deleted-status`) with a `delete_outline` icon, and a `Deleted At: <timestamp>` detail row. Flyway migration `V1.2.1` ensures consistent synchronization between soft-deletion status and internal metadata status. Multi-dimensional aggregations consistently tally all active and deleted resources.
- **Multi-Dimensional Summary Aggregations**: Backend-calculated exact counts stacked across four distinct dimensions with a responsive scrollable container (`max-height: 70vh`) and custom orange scrollbar matching the resource explorer:
  - **By Resource Type** (*VMs*, *Public IPs*, *Buckets*, *VM Disks*, *Databases*, *Kubernetes Clusters*, *DNS Zones*, *DNS Record Sets*, *VPCs*, *Load Balancers*, *Invoices*, *IAM Policies*)
  - **By Project** (e.g. *prod-platform*, *staging-apps*, or *Global / No Project* with automatic project ID-to-name resolution)
  - **By Region**: Normalized canonical regions via Flyway `V1.2.2` displayed with intuitive country labels: `eu01 (Germany)`, `eu02 (Austria)`, and `global`.
  - **By State** (e.g. *ACTIVE*, *RUNNING*, *AVAILABLE*, *HEALTHY*, *HIBERNATED*, *UNHEALTHY*, and *DELETED* with warning accents)
- **Billing Summary**: Aggregated project and organization consumption for the current calendar month in UTC with currency conversions. The Organization total is pinned to the first row, followed by projects ordered descending by costs.
- **Access Issues View & Project Status Matrix**:
  - Automatically monitors and records scraper access results (`ACCESSIBLE`, `ACCESS_DENIED`, `SERVICE_NOT_ENABLED`, `NOT_CHECKED`) per **project × region** across all discovered projects and services (`compute`, `storage`, `network`, `network-vpc`, `public-ip`, `vmdisks`, `iam`, `dns-zone`, `database`, `ske`, `billing`) in a thread-safe registry. `SERVICE_NOT_ENABLED` is only set on explicit HTTP 403 "Service not enabled" responses or explicit structured STACKIT HTTP 404 project-not-enabled payloads (`project.not_found` for Object Storage v2, `resource not found: project` for IaaS v2) — bare or generic 404 "not found" SDK errors are not misclassified as disabled — and it is not counted as an access issue. Matrix cells aggregate the per-region results (`ACCESS_DENIED` > `ACCESSIBLE` > `SERVICE_NOT_ENABLED`), so a service disabled only in one region (e.g. SKE in `eu02`) does not mark the whole project cell as disabled; the per-region breakdown is shown as region chips and in the badge tooltip (see [ADR-0003](adr/0003-access-status-service-not-enabled.md)).
  - Sanitizes and truncates upstream HTTP error bodies (including SDK `ApiException` response bodies) via `StackitConstants.cleanErrorMessage(...)` to a maximum of 500 characters, stripping multiline HTTP response headers and scrubbing internal tokens across both scraper application logs and `AccessIssueRegistry`.
  - Exposes `GET /resources/access-issues` providing a consolidated summary, project-by-service matrix, and active issues detail list.
  - Dedicated **"Access Issues"** tab with live counter badge, KPI summary cards (Total Projects Checked, Affected Projects, Total Access Issues), a 10-column Project × Resource Type status matrix (`Compute`, `Storage`, `VM Disks`, `Load Balancers`, `VPCs`, `IAM`, `Billing`, `DNS Zones`, `Databases`, `SKE (K8s)`) with visual status chips (🟢 `OK`, 🔴 `DENIED`, 🟠 `DISABLED`, ⚪ `N/A`) plus per-region chips (e.g. `eu02: DISABLED`) when a service differs by region, and an active issues diagnostic table (which also surfaces `public-ip` denials) with error logs, HTTP status codes, and search filters.

---

## Integrations & Security

- **MCP Server for AI Agents**: `POST /mcp` exposes a [Model Context Protocol](https://modelcontextprotocol.io) Streamable HTTP endpoint (stateless JSON-RPC 2.0) with read-only tools (`search_resources`, `get_resource`, `get_billing_summary`, `get_access_issues`) and agent skills (prompts: `resource-overview`, `billing-report`, `access-issues-report`) that query the same resource database as the UI. The endpoint is protected by the same OIDC authentication as `/resources/**` (see [MCP Client & IdP Setup Guide](mcp.md), [ADR-0002](adr/0002-mcp-streamable-http-server.md), and [backend/README.md](../backend/README.md#mcp-server)).
- **Opt-In OIDC Authentication (`Quarkus BFF`)**:
  - Single-IdP OpenID Connect authentication (`ApplicationType.HYBRID` with PKCE `S256`) supporting **Keycloak**, **Microsoft Entra ID**, **Amazon Cognito User Pools** (including AWS IAM Identity Center via SAML federation), and **Generic OIDC 1.0** providers via `STACKIT_AUTH_*` environment variables.
  - Browser sessions use AES-GCM encrypted `HttpOnly` split cookies; programmatic API clients can pass `Authorization: Bearer <jwt>` directly to `/resources/**` and the MCP endpoint `/mcp`.
  - See [Authentication Setup Guide](authentication.md) and [ADR-0001](adr/0001-oidc-bff-authentication.md).
