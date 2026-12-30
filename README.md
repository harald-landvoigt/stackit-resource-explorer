# STACKIT Resource Explorer

[![CI Test & Build](https://github.com/harald-landvoigt/stackit-resource-explorer/actions/workflows/ci.yml/badge.svg)](https://github.com/harald-landvoigt/stackit-resource-explorer/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
![Java 21 / Quarkus](https://img.shields.io/badge/Backend-Java_21_%2F_Quarkus-ff6f00)
![Angular 21](https://img.shields.io/badge/Frontend-Angular_21-dd0031)
[![Container Images](https://img.shields.io/badge/GHCR-Container_Images-181717)](https://github.com/harald-landvoigt/stackit-resource-explorer/pkgs/container/stackit-resource-explorer%2Fbackend)

A comprehensive resource discovery, cataloging, querying, and visual exploration platform designed for the **STACKIT** cloud hyperscaler.

The application consists of a high-performance **Quarkus (Java 21)** backend, an **Angular (Angular Material M3)** frontend with a modern black-and-orange theme, and a **PostgreSQL** relational database.

[Backend Docs](backend/README.md) · [Frontend Docs](frontend/README.md) · [Authentication Guide](docs/authentication.md) · [MCP Client & IdP Guide](docs/mcp.md) · [Architecture Decisions](docs/adr/README.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [License](LICENSE)

> [!WARNING]
> **Early Project Status**: This project is in active, early-stage development. APIs, data schemas, and UI components may evolve rapidly. Built-in OIDC user authentication is **opt-in and disabled by default** (`STACKIT_AUTH_ENABLED=false`)—either enable OIDC authentication ([Authentication Guide](docs/authentication.md)) or deploy inside a trusted network / behind an authenticating reverse proxy (see [SECURITY.md](SECURITY.md)). Feedback, issues, and contributions are welcome!

---

## UI Preview

> [!NOTE]
> These screenshots capture an earlier UI release (prior to SKE Kubernetes clusters, Managed Databases, DNS Zones & Record Sets, Access Issues matrix, Share deep-linking, and normalized region labels).

### 1. Unified Cloud Dashboard & Multi-Dimensional Aggregations
![STACKIT Resource Explorer - Overview](docs/assets/Screenshot-1.png)

### 2. Live Full-Text Search & Real-Time Filtering
![STACKIT Resource Explorer - Search Filtering](docs/assets/Screenshot-2.png)

### 3. Deep Metadata & IP Address Search
![STACKIT Resource Explorer - Deep IP Search](docs/assets/Screenshot-3.png)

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

---

## Core Capabilities

- **Automatic Multi-Project Discovery**: Automatically discovers the parent organization and recursively traverses the entire folder hierarchy to crawl all nested projects using the STACKIT Resource Manager API.
- **Complete, Unlimited Scraping**: Every paged STACKIT API (Resource Manager, Application Load Balancer, DNS, Managed Databases, SKE) is followed to the last page, with loop guards against misbehaving cursors. This keeps soft-delete detection accurate, since resources missing from a scrape are marked as deleted. See [backend/README.md](backend/README.md#pagination--scrape-completeness) for the per-API paging strategy.
- **Compute Scraper (Virtual Machines & Public IP Auditing)**:
  - Scrapes VM instances across all discovered projects and configured regions via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/servers`).
  - Captures rich metadata: Availability Zone (mapped into region), power status (`RUNNING`, `SHUTOFF`), machine type/size, boot volume ID & termination policy, attached volume IDs, security groups, SSH keypair names, and IPv4/public IP addresses.
  - **Public IP History & Auditing**: Maintains an append-only timeline of all public IP addresses that have ever been assigned to each VM (`publicIpHistory`), preserving exact first-seen and last-seen timestamps and active/historical status badges (`[Active (since <date>)]` vs. `[Historical (<firstSeen> – <lastSeen>)]`). All historical IPs remain indexed in PostgreSQL full-text search and survive VM IP rotations and soft-deletion.
  - Automatically parses server labels and maps them to resource tags.
- **Storage Scrapers**:
  - **Object Storage & S3 Security Analysis**: Catalogs buckets and regional endpoints. Uses dynamic Just-In-Time (JIT) S3 access credentials to inspect bucket ACLs, raw bucket policy JSON, and compliance locks (Object Lock & retention periods). Evaluates public exposure risks, applying status badges: 🔴 **Public** (with exposure method), 🟢 **Private**, or 🟠 **UNKNOWN** (when ACL data is unreadable or JIT access is forbidden). Provides an expandable policy and ACL viewer in the UI.
  - **VM Disks (Block Storage & Attachment Tracking)**: Catalogs persistent block storage volumes via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/volumes`), capturing volume size, status, performance class, source, and server attachments. Cross-references active compute instances in the project to reliably detect attached servers (including deallocated/shelved servers where Cinder reports `volume.getServerId() == null`) and resolve parent server names. Accurately identifies idle/orphan volumes with `attached: false` and `attachmentStatus: "UNATTACHED"`, indexed in PostgreSQL for instant full-text discovery.
- **Network Scrapers**:
  - **Virtual Private Clouds (VPC)**: Catalogs network VPC topologies via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/networks`), capturing prefixes, gateway routing, and labels.
  - **Load Balancers**: Catalogs application load balancers, listeners, and target pools via the STACKIT Application Load Balancer API, following `nextPageId` cursors (`pageSize=1000`) so projects with more than one page of load balancers are scraped completely.
  - **Public IPs (Attached & Unattached / Floating)**: Directly catalogs standalone public IP allocations across all projects and regions via the STACKIT IaaS v2 API (`/v2/projects/{projectId}/regions/{region}/public-ips`). Accurately distinguishes attached IPs from unattached/floating IPs (`attached: true|false`, `attachmentStatus: "ATTACHED"|"UNATTACHED"`), correlates network interfaces with compute VM instances to resolve parent server IDs and server names, and identifies unattached allocations across both `eu01` and `eu02`. Soft-deleted when released in STACKIT.
- **IAM & Authentication Scraper**: Recursively catalogs identities, permissions, and authentication flows across all discovered projects:
  - **Members (Access Control)**: Project-level role bindings for users, groups, and service accounts via the STACKIT Authorization API (`/v2/project/{projectId}/members`). Correlates project members to service accounts to inherit authentication scheme metadata.
  - **Service Accounts (Defined Identities)**: Service accounts defined within each project via the STACKIT Service Account API (`/v2/projects/{projectId}/service-accounts`).
  - **S3 Access Keys & Credentials Groups**: Catalogs persistent Object Storage S3 access keys and credentials groups across all configured regions (`eu01`, `eu02`), tracking key expiration (`ACTIVE` vs. `EXPIRED`), credentials groups, and HMAC key IDs while excluding transient audit keys (`resource-explorer-audit`). Fully supports non-expiring keys ("Never expires") mapped to `expires: "Never"` and status `ACTIVE`.
  - **Authentication Scheme & Deprecation Detection**:
    - Distinguishes modern asymmetric RSA/ECDSA key pairs (`Key Flow (RSA_2048)`), human SSO (`OIDC / Enterprise SSO`), persistent S3 credentials (`S3 HMAC Key`), and platform-managed identities.
    - Detects and tags legacy static API secrets (`Token Flow (Deprecated)` - *"The legacy model where a long-lived, static API secret acted directly as a bearer token."*), exposing active token counts and expiration dates.
- **DNS Zones & Record Sets Scraper**:
  - Scrapes DNS zones (`/v1/projects/{projectId}/zones`) as `dns-zone` entities and all configured record sets (A, AAAA, CNAME, MX, TXT, etc.) as standalone `dns-record-set` entities with automated pagination.
  - Automatically correlates record target IPs with cataloged Public IPs and VM instances, presenting contextual infrastructure link badges (`[VM: <serverName>]`, `[Public IP]`).
  - Implements granular soft-deletion tracking (`deletedAt`) when record sets are removed from zones.
- **Managed Database Scraper**:
  - Discovers and catalogs managed database instances across multiple STACKIT database engines:
    - **Regional Engines**: PostgreSQL Flex, SQL Server Flex, MongoDB Flex, MariaDB, OpenSearch, and Key-Value Store (Valkey) across configured regions (`eu01`, `eu02`). Redis has been deprecated on STACKIT and is excluded from scraping.
  - Performs per-instance detail enrichment (including `/v2` + `/v3` endpoint merging for PostgreSQL Flex and SQL Server Flex) to capture engine type, sizing flavors (`flavor`, `cpu`, `memory`, `planId`), storage capacity (GB) and `storageClass`, replicas, version, backup schedules, connection endpoints (`host`, `port`), network access scope (`accessScope`), ACL IP allowlists (`network.acl`, `acl.items`, `parameters.sgw_acl`), custom `labels` (mapped to both resource tags and metadata), and Cloud Foundry / OSB attributes (`cfGuid`, `cfSpaceGuid`, `cfOrganizationGuid`, `dashboardUrl`, suppressing raw base64 `imageUrl` data).
  - Emits real-time operational `INFO` logs detailing the target project ID, project name, region, and database engine type being scraped.
  - Fault-tolerant design: explicitly disabled services (HTTP 403 "Service not enabled") are recorded as `SERVICE_NOT_ENABLED` and allow clean soft-deletion of decommissioned instances; permission restrictions (HTTP 401/403) are tracked in the Access Issue Registry, while unexpected failures (including generic HTTP 404 or 5xx responses) log at `WARN` and skip soft-deletion.
- **SKE (STACKIT Kubernetes Engine) Scraper**:
  - Discovers and catalogs Kubernetes clusters across all accessible projects and configured regions (`eu01`, `eu02`, etc.) via the SKE v2 API (`/v2/projects/{projectId}/regions/{region}/clusters`, plus optional detail lookup), using an unpaged initial request and following cursor/token, offset/limit, or page-number/count-fallback pagination (preserving the server's default page size unless echoed) with deduplication and loop/truncation guards (`softDeleteMissing` skipped on errors or truncated paging).
  - Assigns region-prefixed `resourceId` values (`<region>/<clusterName>`) and deterministic UUIDs (`<projectId>/<region>/<clusterName>`), capturing normalized health states (`HEALTHY`, `HIBERNATED`, `UNHEALTHY`, `RECONCILING`, `CREATING`, `DELETING`, `HIBERNATING`, `WAKINGUP`, etc.), Kubernetes control-plane versions, node pool topologies and autoscaling rollups (`nodepoolCount`, `minNodesTotal`, `maxNodesTotal`, `availabilityZones`, machine types, OS images, volume types/sizes, CRI, labels/taints), maintenance windows, auto-update flags, hibernation schedules, egress/pod CIDRs, and extensions (`acl`, `observability`/`argus`, `dns`).
  - Cross-references cluster VPC network IDs against active `network-vpc` entities (`matchedVpcName`), populates searchable FTS tags (`platform=kubernetes`, `k8s-version`, `nodepools`, `nodes-range`, `hibernated`, `acl-enabled`, `access-scope`, `auto-update-k8s`, `auto-update-os`, `observability`, plus cluster labels), and audits security posture (`PUBLIC_API_NO_ACL`, `ACL_ALLOW_ALL_CIDR`, `PRIVILEGED_CONTAINERS_ENABLED`, `K8S_AUTO_UPDATE_DISABLED`, `OS_AUTO_UPDATE_DISABLED`).
  - Strictly read-only: never invokes `/credentials`, `/kubeconfig`, or `/rotate-credentials` endpoints.
- **Cost & Consumption Scraper**: Periodically queries the **STACKIT Cost API v3** (`https://cost.api.stackit.cloud/v3/costs/{customerAccountId}`) for the current calendar month in UTC:
  - Catalogs expenses for each project (`billing`) and computes the aggregate organization total (`billing-org`).
  - Automatically converts amounts from cents to EUR.
  - Runs strictly on its scheduled interval with `AtomicBoolean` and `ConcurrentExecution.SKIP` guards; `GET /resources/billing-summary` serves a pure read-only database query to prevent DoS amplification.
- **Interactive UI Dashboard**:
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
    - Automatically monitors and records scraper access results (`ACCESSIBLE`, `ACCESS_DENIED`, `SERVICE_NOT_ENABLED`, `NOT_CHECKED`) per **project × region** across all discovered projects and services (`compute`, `storage`, `network`, `network-vpc`, `public-ip`, `vmdisks`, `iam`, `dns-zone`, `database`, `ske`, `billing`) in a thread-safe registry. `SERVICE_NOT_ENABLED` is only set on explicit HTTP 403 "Service not enabled" responses or explicit structured STACKIT HTTP 404 project-not-enabled payloads (`project.not_found` for Object Storage v2, `resource not found: project` for IaaS v2) — bare or generic 404 "not found" SDK errors are not misclassified as disabled — and it is not counted as an access issue. Matrix cells aggregate the per-region results (`ACCESS_DENIED` > `ACCESSIBLE` > `SERVICE_NOT_ENABLED`), so a service disabled only in one region (e.g. SKE in `eu02`) does not mark the whole project cell as disabled; the per-region breakdown is shown as region chips and in the badge tooltip (see [ADR-0003](docs/adr/0003-access-status-service-not-enabled.md)).
    - Sanitizes and truncates upstream HTTP error bodies (including SDK `ApiException` response bodies) via `StackitConstants.cleanErrorMessage(...)` to a maximum of 500 characters, stripping multiline HTTP response headers and scrubbing internal tokens across both scraper application logs and `AccessIssueRegistry`.
    - Exposes `GET /resources/access-issues` providing a consolidated summary, project-by-service matrix, and active issues detail list.
    - Dedicated **"Access Issues"** tab with live counter badge, KPI summary cards (Total Projects Checked, Affected Projects, Total Issues), a 10-column Project × Resource Type status matrix (`Compute`, `Storage`, `VM Disks`, `Load Balancers`, `VPCs`, `IAM`, `Billing`, `DNS Zones`, `Databases`, `SKE (K8s)`) with visual status chips (🟢 `OK`, 🔴 `DENIED`, 🟠 `DISABLED`, ⚪ `N/A`) plus per-region chips (e.g. `eu02: DISABLED`) when a service differs by region, and an active issues diagnostic table (which also surfaces `public-ip` denials) with error logs, HTTP status codes, and search filters.
- **MCP Server for AI Agents**: `POST /mcp` exposes a [Model Context Protocol](https://modelcontextprotocol.io) Streamable HTTP endpoint (stateless JSON-RPC 2.0) with read-only tools (`search_resources`, `get_resource`, `get_billing_summary`, `get_access_issues`) and agent skills (prompts: `resource-overview`, `billing-report`, `access-issues-report`) that query the same resource database as the UI. The endpoint is protected by the same OIDC authentication as `/resources/**` (see [MCP Client & IdP Setup Guide](docs/mcp.md), [ADR-0002](docs/adr/0002-mcp-streamable-http-server.md), and [backend/README.md](backend/README.md#mcp-server)).
- **High-Performance Architecture & Flyway Migrations**:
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
- **Opt-In OIDC Authentication (`Quarkus BFF`)**:
  - Single-IdP OpenID Connect authentication (`ApplicationType.HYBRID` with PKCE `S256`) supporting **Keycloak**, **Microsoft Entra ID**, **Amazon Cognito User Pools** (including AWS IAM Identity Center via SAML federation), and **Generic OIDC 1.0** providers via `STACKIT_AUTH_*` environment variables.
  - Browser sessions use AES-GCM encrypted `HttpOnly` split cookies; programmatic API clients can pass `Authorization: Bearer <jwt>` directly to `/resources/**` and the MCP endpoint `/mcp`.
  - See [Authentication Setup Guide](docs/authentication.md) and [ADR-0001](docs/adr/0001-oidc-bff-authentication.md).

---

## What's Missing / Planned Roadmap

While the Resource Explorer provides robust automated discovery and real-time search across core STACKIT infrastructure, the following architectural and enterprise capabilities are planned for upcoming releases:

- **Instance Profiles & Workload Identity (Zero Static Secrets)**:
  - Currently, the backend authenticates using a mounted service account JSON key file (`scraper.json`).
  - *Planned*: Support for STACKIT VM metadata service / instance profiles and SKE Workload Identity tokens, eliminating the need to generate, rotate, and mount static JSON key files.

- **User Authentication & Role-Based Access Control (OIDC / SSO / RBAC)**:
  - **OIDC Authentication (Implemented, Opt-In)**: Single-IdP OpenID Connect authentication (`STACKIT_AUTH_ENABLED=true`) protects the Angular dashboard, the `/resources/**` REST endpoints, and the `/mcp` MCP endpoint (see [Authentication Setup Guide](docs/authentication.md)).
  - **Granular Role-Based Access Control (RBAC)** *(Planned)*: Role/group-based authorization to scope visibility (e.g. restricting billing summaries or specific STACKIT projects by user team).

- **Expanded STACKIT Resource Coverage**:
  - **Messaging Services**: RabbitMQ service instances.
  - **Secrets Manager**: Vault instances, active secrets status, and encryption key rotation states.
  - **Observability (Argus / LogMe)**: Centralized monitoring, alerting, and OpenSearch logging clusters.

- **Near Real-Time Event-Driven Ingestion**:
  - Currently, cataloging relies on scheduled polling intervals (`1h` default).
  - *Planned*: Event-driven ingestion using STACKIT audit log streaming or webhooks for near real-time updates upon resource creation, modification, or teardown.

- **Historical Change Auditing & Drift Tracking**:
  - Currently, resources update their current state snapshot and track soft-deletion (`deletedAt`).
  - *Planned*: Point-in-time configuration history and change timeline (e.g., detecting when a private S3 bucket became public or when security group rules were modified).

- **Cost Optimization & FinOps Recommendations**:
  - Expanding on unattached disk and floating public IP detection to provide automated cost-saving recommendations (e.g., calculating monthly savings for purging orphan block storage or right-sizing underutilized VMs).

- **Compliance & Inventory Export**:
  - 1-click export of discovered resources, security findings, and orphan disks to CSV / JSON / PDF.
  - Native Prometheus `/metrics` endpoint exposing discovery counts, scraper latency, and security finding gauges.

- **Automated Terraform Setup for Scraper Service Account & IAM Roles**:
  - Currently, administrators must manually provision the service account and assign organization or per-service roles (e.g. `objectstorage.admin`, `project.auditor`, etc.).
  - *Planned*: Provide ready-to-use Terraform / OpenTofu modules leveraging the official STACKIT Terraform Provider to automatically provision the scraper service account, bind minimal required roles across organization or folder hierarchies, and export credentials.

- **Native Multi-Architecture Container Images (ARM64 / Apple Silicon)**:
  - Currently, pre-built container images published to GHCR are built for `linux/amd64` only; running them on Apple Silicon Macs relies on Docker Desktop or OrbStack emulation (Rosetta 2 / QEMU) with platform mismatch warnings.
  - *Planned*: Configure CI/CD (`publish-containers.yml`) to publish multi-platform container manifests (`linux/amd64,linux/arm64`) for both backend (Quarkus Jib) and frontend (Docker Buildx) for seamless, native execution on ARM64 hardware.

---

## Scraper Service Account Prerequisites & IAM Permissions

To crawl projects, services, and billing across an organization or project hierarchy, the scraper service account key (`scraper.json`) requires appropriate STACKIT IAM permissions.

Access can be granted via **Predefined Roles** or by creating a single **Custom Scraper Role** containing the 137 permissions listed below.

### Recommended Roles
* **Organization / Folder Level**:
  * `project.auditor` or `reader` / `viewer` across the organization or folder tree.
* **Per-Service Roles (if using granular permissions)**:

| Service Domain | Recommended Role | Exact Permissions |
| :--- | :--- | :--- |
| **Resource Manager** | `resourcemanager.organization.viewer`, `resourcemanager.project.viewer` | `resource-manager.organization.get`, `resource-manager.organization.direct.get`, `resource-manager.project.get`, `resource-manager.project.list`, `resource-manager.folder.get`, `resource-manager.folder.list`, `resource-manager.iam-policy.get` |
| **Compute (VMs)** | `iaas.viewer` or `iaas.admin` | `iaas.server.get`, `iaas.server.list`, `iaas.server.metadata.get`, `iaas.server.nic.list`, `iaas.server.service-account.list`, `iaas.server.volume.get`, `iaas.server.volume.list`, `iaas.machine-type.get`, `iaas.machine-type.list`, `iaas.image.get`, `iaas.image.list`, `iaas.keypair.get`, `iaas.keypair.list`, `iaas.security-group.get`, `iaas.security-group.list`, `iaas.security-group.rule.get`, `iaas.security-group.rule.list`, `iaas.affinity-group.get`, `iaas.affinity-group.list` |
| **VM Disks (Storage)** | `iaas.viewer` or `iaas.admin` | `iaas.volume.get`, `iaas.volume.list`, `iaas.server.volume.get`, `iaas.server.volume.list`, `iaas.snapshot.get`, `iaas.snapshot.list`, `iaas.backup.get`, `iaas.backup.list` |
| **Public IPs & Virtual IPs** | `iaas.viewer` or `iaas.admin` | `iaas.public-ip.get`, `iaas.public-ip.list`, `iaas.virtual-ip.get`, `iaas.virtual-ip.list` |
| **Networks & VPC** | `iaas.viewer` or `iaas.admin` | `iaas.network.get`, `iaas.network.list`, `iaas.nic.get`, `iaas.nic.list`, `iaas.network-area.*`, `vpc.get`, `vpc.list`, `vpc.network-range.*`, `vpc.region.*`, `vpc.role-binding.*`, `vpc.routing-table.*` |
| **Load Balancers** | `loadbalancer.auditor` or `loadbalancer.viewer` | `alb.loadbalancer.get`, `alb.loadbalancer.list`, `nlb.loadbalancer.get`, `nlb.loadbalancer.list`, `lb-ip-lists.loadbalancer.get`, `lb-ip-lists.loadbalancer.list` |
| **Object Storage (Basic Discovery)** | `objectstorage.auditor` or `objectstorage.viewer` | `object-storage.bucket.list`, `object-storage.service.list` (lists buckets; public exposure status will be UNKNOWN) |
| **Object Storage (S3 Security Audit)** | `objectstorage.admin` or custom role | Full 10 scraper permissions (see details below) for JIT S3 key minting, compliance lock inspection, and ACL/policy scraping |
| **S3 Access Keys (IAM)** | `objectstorage.auditor` or `objectstorage.viewer` | `object-storage.credentials-group.list`, `object-storage.access-key.list`, `object-storage.service-account.list` (read-only inventory of credentials groups and S3 access keys across regions) |
| **IAM Members & Roles** | `iam.viewer` or `authorization.auditor` | `iam.member.get`, `iam.role.get`, `iam.role.list` |
| **Service Accounts & Credentials** | `service-account.viewer` or `service-account.auditor` | `iam.service-account.get`, `iam.service-account.list` |
| **DNS Zones & Record Sets** | `dns.viewer` or `dns.auditor` | `dns.zone.get`, `dns.zone.list` |
| **Billing / Cost** | `cost.viewer` or `billing.viewer` | `cost-management.billing.get`, `cost-management.cost-report.schedule.list`, `cost-management.pricing.savings-plan.get`, `cost-management.pricing.savings-plan.list` |
| **Databases (PostgreSQL Flex, MongoDB Flex, MariaDB, OpenSearch, Valkey)** | `project.auditor` or per-engine viewer/auditor roles | Read access to regional `/v2/projects/{projectId}/regions/{region}/instances` endpoints across configured regions |
| **Databases (SQL Server Flex)** | `sqlserver-flex.viewer` | `sqlserver-flex.instance.get`, `sqlserver-flex.instance.list`, `sqlserver-flex.database.get`, `sqlserver-flex.flavor.list`, `sqlserver-flex.storage.list`, `sqlserver-flex.backup.list`, `sqlserver-flex.user.list`, `sqlserver-flex.version.list`, `sqlserver-flex.metric.list`, `sqlserver-flex.restore.list`, `sqlserver-flex.role.list`, `sqlserver-flex.collation.list`, `sqlserver-flex.compatlevel.list` |
| **SKE (Kubernetes)** | `ske.viewer` or `ske.auditor` | `ske.cluster.get`, `ske.cluster.list`, `ske.project.get`, `ske.version.list` |
| **Server Backup & Update** | `server-backup.viewer`, `server-update.viewer` | `server-backup.backup.*`, `server-backup.backup-schedule.*`, `server-backup.policy.list`, `server-backup.service.get`, `server-update.update.*`, `server-update.update-schedule.*`, `server-update.policy.list`, `server-update.service.get` |
| **Private Endpoints & Security** | `private-endpoint.viewer`, `ufw.viewer` | `private-endpoint.instance.info.list`, `private-endpoint.network-range.*`, `ufw.folder.list`, `ufw.organization.list`, `audit-log.entry.get`, `container-registry.project.permission.view`, `run-command.*` |

---

### Custom Scraper Role: Complete Permissions List (137 Permissions)

For simplified administration, you can create a single custom IAM role (e.g. `resource-explorer-scraper`) at the Organization or Project level containing the following **137 permissions**:

<details open>
<summary><strong>Alphabetical Permissions List (137 permissions)</strong></summary>

```text
alb.loadbalancer.get
alb.loadbalancer.list
audit-log.entry.get
container-registry.project.permission.view
cost-management.billing.get
cost-management.cost-report.schedule.list
cost-management.pricing.savings-plan.get
cost-management.pricing.savings-plan.list
dns.zone.get
dns.zone.list
iaas.affinity-group.get
iaas.affinity-group.list
iaas.backup.get
iaas.backup.list
iaas.image.get
iaas.image.list
iaas.keypair.get
iaas.keypair.list
iaas.machine-type.get
iaas.machine-type.list
iaas.network-area.get
iaas.network-area.list
iaas.network-area.project.list
iaas.network-area.range.get
iaas.network-area.range.list
iaas.network-area.route.get
iaas.network-area.route.list
iaas.network-area.rt.get
iaas.network-area.rt.list
iaas.network-area.rt.route.get
iaas.network-area.rt.route.list
iaas.network.get
iaas.network.list
iaas.nic.get
iaas.nic.list
iaas.project.get
iaas.public-ip.get
iaas.public-ip.list
iaas.quota.get
iaas.regional-network-area.get
iaas.regional-network-area.list
iaas.request.get
iaas.resource.request.get
iaas.security-group.get
iaas.security-group.list
iaas.security-group.rule.get
iaas.security-group.rule.list
iaas.server.get
iaas.server.list
iaas.server.metadata.get
iaas.server.nic.list
iaas.server.service-account.list
iaas.server.volume.get
iaas.server.volume.list
iaas.snapshot.get
iaas.snapshot.list
iaas.virtual-ip.get
iaas.virtual-ip.list
iaas.volume.get
iaas.volume.list
iam.member.get
iam.role.get
iam.role.list
iam.service-account.get
iam.service-account.list
lb-ip-lists.loadbalancer.get
lb-ip-lists.loadbalancer.list
nlb.loadbalancer.get
nlb.loadbalancer.list
object-storage.access-key.create
object-storage.access-key.delete
object-storage.access-key.list
object-storage.bucket.list
object-storage.compliance-lock.list
object-storage.credentials-group.create
object-storage.credentials-group.delete
object-storage.credentials-group.list
object-storage.service-account.list
object-storage.service.list
private-endpoint.instance.info.list
private-endpoint.network-range.get
private-endpoint.network-range.list
resource-manager.folder.get
resource-manager.folder.list
resource-manager.iam-policy.get
resource-manager.organization.direct.get
resource-manager.organization.get
resource-manager.project.get
resource-manager.project.list
run-command.agent.get
run-command.command-template.get
run-command.command.get
run-command.command.list
server-backup.backup-schedule.get
server-backup.backup-schedule.list
server-backup.backup.get
server-backup.backup.list
server-backup.policy.list
server-backup.service.get
server-update.policy.list
server-update.service.get
server-update.update-schedule.get
server-update.update-schedule.list
server-update.update.get
server-update.update.list
ske.cluster.get
ske.cluster.list
ske.project.get
ske.version.list
sqlserver-flex.backup.list
sqlserver-flex.collation.list
sqlserver-flex.compatlevel.list
sqlserver-flex.database.get
sqlserver-flex.flavor.list
sqlserver-flex.instance.get
sqlserver-flex.instance.list
sqlserver-flex.metric.list
sqlserver-flex.restore.list
sqlserver-flex.role.list
sqlserver-flex.storage.list
sqlserver-flex.user.list
sqlserver-flex.version.list
ufw.folder.list
ufw.organization.list
vpc.get
vpc.list
vpc.network-range.get
vpc.network-range.list
vpc.network-range.role-binding.get
vpc.region.get
vpc.region.list
vpc.role-binding.get
vpc.routing-table.get
vpc.routing-table.list
vpc.routing-table.role-binding.get
vpc.routing-table.static-route.get
vpc.routing-table.static-route.list
```
</details>

---

### Object Storage Scraper Role & Granular IAM Permissions

To enable the full S3 Security Audit (inspecting bucket ACLs, bucket policies, and compliance locks without degradation), the scraper service account requires either the predefined `objectstorage.admin` role or a custom IAM role with the following **10 permissions**:

```
object-storage.access-key.create
object-storage.access-key.delete
object-storage.access-key.list
object-storage.bucket.list
object-storage.compliance-lock.list
object-storage.credentials-group.create
object-storage.credentials-group.delete
object-storage.credentials-group.list
object-storage.service-account.list
object-storage.service.list
```

#### Why Each Permission is Needed:
* **`object-storage.bucket.list`**: Lists all storage buckets in each region (`GET /v1/projects/{projectId}/buckets`).
* **`object-storage.service.list`**: Discovers enabled Object Storage service regions (`GET /v1/projects/{projectId}/regions`).
* **`object-storage.compliance-lock.list`**: Reads project-level compliance lock and retention configurations (`GET /v1/projects/{projectId}/compliance-lock`).
* **`object-storage.credentials-group.create`**: Creates the dedicated ephemeral audit credentials group (`resource-explorer-audit`) in the target project.
* **`object-storage.credentials-group.list`**: Checks for an existing audit credentials group before creating a new one.
* **`object-storage.credentials-group.delete`**: Cleans up the audit credentials group upon cleanup.
* **`object-storage.access-key.create`**: Mints a short-lived (15-minute) S3 access key pair (`accessKey` / `secretAccessKey`) used exclusively for data-plane inspection.
* **`object-storage.access-key.list`**: Queries active access keys within the audit credentials group.
* **`object-storage.access-key.delete`**: Immediately deletes the ephemeral access key upon completion of the scrape in a `finally` block.
* **`object-storage.service-account.list`**: Lists service accounts associated with Object Storage credentials and groups.

> [!WARNING]
> ### Storage Admin (`objectstorage.admin`) or Custom Scraper Role Required for S3 ACL & Policy Scraping
> In STACKIT Object Storage, S3 access keys cannot have fine-grained permissions attached directly, nor can S3 data-plane credentials be derived from a service user without creating credentials groups and access keys.
> To inspect bucket ACLs, bucket policies, and compliance locks, the scraper uses **dynamic Just-In-Time (JIT) S3 credential minting**: it creates an ephemeral audit credentials group (`resource-explorer-audit`) and a temporary access key, queries the regional S3 data plane, and immediately deletes both the access key and credentials group in a `finally` block.
> 
> **You MUST assign either the `objectstorage.admin` (Storage Admin) role or a custom role containing the 10 permissions above** to the service account on target projects (or at the organization/folder level).
> 
> - **With `objectstorage.admin` or custom scraper role**: The scraper evaluates bucket exposure as **Public** (🔴) or **Private** (🟢), and records granular ACL grants and bucket policy statements.
> - **Without these permissions** (e.g., if only `objectstorage.viewer` or `objectstorage.auditor` is assigned): The scraper can list bucket names via the control-plane API, but JIT key generation will fail with `403 Forbidden`. The scraper gracefully degrades by recording the `ACL_NOT_ACCESSIBLE` security finding, tagging the bucket with `is-public: unknown`, and rendering an **orange badge for UNKNOWN** (🟠).
> - **Read-Only S3 Access Key Discovery**: In contrast to the S3 Security Audit, cataloging existing S3 access keys and credentials groups under IAM only requires read permissions (`object-storage.credentials-group.list` and `object-storage.access-key.list`), available in `objectstorage.auditor` or `objectstorage.viewer`.

### Resilient Scraping & Code Quality Standards

All scrapers and backend services follow structured, non-blocking operational, complexity, and logging standards:
- **Cognitive Complexity (< 15)**: Every method across backend services, utilities, and scrapers must maintain a Cognitive Complexity strictly `< 15` (enforcing SonarLint rule `java:S3776`). Workflows with nested branching, loops, or complex error handling are decomposed into focused, single-responsibility helper methods.
- **Immutability & Final Modifiers**: All method parameters and local variables that are not reassigned must declare the `final` modifier.
- **Operational Progress (`INFO`)**: Scraper run start and completion, project hierarchy traversal, per-database engine/region dispatch, and discovered resource counts are logged at `INFO` level.
- **Permission Denials (`WARN`)**: When a service account lacks access to a specific service or project (HTTP 401/403, Unauthorized, Forbidden — excluding explicit HTTP 403 "Service not enabled" responses), a concise `WARN` log is issued with the project, region, and sanitized error message (`StackitConstants.cleanErrorMessage`), and the issue is recorded in `AccessIssueRegistry`. The scraper does not fail or abort; it proceeds with the remaining projects and regions.
- **Disabled / Unactivated Services (`DEBUG` / `INFO`)**: Only explicit disabled-service responses — HTTP 403 "Service not enabled" and explicit structured STACKIT HTTP 404 project-not-enabled SDK payloads (`project.not_found` for Object Storage v2, `resource not found: project` for IaaS v2) — are classified as `SERVICE_NOT_ENABLED`, logged at `DEBUG` or `INFO` without raising warnings, and allow clean `softDeleteMissing` (see [ADR-0003](docs/adr/0003-access-status-service-not-enabled.md)). Bare or generic HTTP 404 responses are treated as unexpected failures (logged at `WARN`, skipping `softDeleteMissing`).
- **Data Validation & Resiliency (`WARN` / `ERROR`)**: Any schema anomalies, network timeouts, or unexpected API responses caught in exception blocks are strictly logged at `WARN` or `ERROR` level (never demoted to `INFO`) to guarantee visibility of suppressed issues.
- **Ephemeral S3 Credential Safety**: Dynamic S3 key management (`S3JitKeyManager`) enforces immediate deletion of minted access keys in `finally` and exception catch blocks if client configuration or connection fails partway, preventing credential leaks.

---

## Quickstart with Docker Compose

### Option A: Run Pre-built Images from GitHub Container Registry (Recommended)

You can run the entire stack without cloning the repository or installing build dependencies:

1. **Download the Docker Compose file**:
   ```bash
   curl -sSL -O https://raw.githubusercontent.com/harald-landvoigt/stackit-resource-explorer/main/docker/docker-compose.yml
   ```

2. **Provide your STACKIT Service Account Key**:
   - **Default**: Place your key as `scraper.json` in the same directory:
     ```bash
     cp /path/to/your/sa-key.json ./scraper.json
     ```
   - **Custom path via `.env`**:
     ```bash
     echo "STACKIT_KEY_FILE=/absolute/path/to/my-sa-key.json" > .env
     ```
   - **Custom path via inline variable**:
     ```bash
     STACKIT_KEY_FILE=/absolute/path/to/my-sa-key.json docker compose up -d
     ```

3. **Start the containers**:
   ```bash
   docker compose up -d
   ```
   Docker will automatically pull the pre-built images from GHCR:
   - Backend: `ghcr.io/harald-landvoigt/stackit-resource-explorer/backend:latest` (or `:1`, `:1.0`, `:1.0.0`, `:edge`)
   - Frontend: `ghcr.io/harald-landvoigt/stackit-resource-explorer/frontend:latest` (or `:1`, `:1.0`, `:1.0.0`, `:edge`)
   - Database: `postgres:15-alpine`

---

### Option B: Build & Run from Source (Local Development)

If you have cloned the repository and wish to build containers locally from source:

1. **Provide Service Account Key**:
   - By default, the compose override looks for `../../.keys/scraper.json` relative to `docker/` (i.e. `.keys/scraper.json` one directory above the cloned repository root, keeping credentials outside the git checkout).
   - Or configure your key path using `.env`:
     ```bash
     cd docker
     cp .env.example .env
     # Edit STACKIT_KEY_FILE=/path/to/your/sa-key.json in .env
     ```
   - Or pass it inline:
     ```bash
     STACKIT_KEY_FILE=/path/to/your/sa-key.json docker compose up -d --build
     ```

2. **Start the Stack with Local Build**:
   ```bash
   cd docker
   docker compose up -d --build
   ```
   *(Docker Compose automatically merges `docker-compose.override.yml` to build backend and frontend images from local source).*

3. **Alternatively, build the backend image directly with Quarkus Jib**:
   ```bash
   cd ../backend
   ./mvnw package -DskipTests -Dquarkus.container-image.build=true
   ```

### Services & Port Mappings

| Service | Port | Description |
| :--- | :--- | :--- |
| **Frontend** | `${FRONTEND_PORT:-8081}:80` | Angular Web Dashboard & Nginx reverse proxy (listening on container port `80` with hardened security headers: `X-Frame-Options: SAMEORIGIN`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`, CSP) |
| **Backend** | Internal (`backend:8080`) | Quarkus REST API & Scheduled Scraper Engine (proxied via Nginx `proxy_pass http://backend:8080`) |
| **Database** | Internal (`database:5432`) | PostgreSQL persistence store (isolated on internal network) |

> [!NOTE]
> `docker/docker-compose.yml` uses default local development PostgreSQL credentials (`resource-explorer` / `stackit`). Update `POSTGRES_PASSWORD` and `QUARKUS_DATASOURCE_PASSWORD` before deploying beyond local development.

---

## Configuration & Environment Variables

### Docker Compose Variables (Host Level)

These variables can be set in a `.env` file (see `docker/.env.example`) or passed directly on the command line:

| Variable | Default (Standalone) | Default (Local Repo) | Description |
| :--- | :--- | :--- | :--- |
| `STACKIT_KEY_FILE` | `./scraper.json` | `../../.keys/scraper.json` | Host path to your STACKIT service account JSON key (`../../.keys/scraper.json` resolves to `.keys/scraper.json` one level above the repository root) |
| `FRONTEND_PORT` | `8081` | `8081` | Host port mapped to Nginx container port `80` (e.g. set `FRONTEND_PORT=80` for direct HTTP access) |
| `STACKIT_REGIONS` | `eu01,eu02` | `eu01,eu02` | Comma-separated list of STACKIT regions to scrape |
| `IMAGE_TAG` | `latest` | `latest` | Container image tag pulled from GHCR (`backend` & `frontend`). Supported: `latest`, `edge`, `1`, `1.0`, `1.0.0` |
| `STACKIT_*_DELAY` | `0s`–`5m` | `0s`–`5m` | Optional staggered startup delay overrides per scraper (e.g. `STACKIT_COMPUTE_DELAY` through `STACKIT_SKE_DELAY`) |

### Backend Scraper & Application Variables (Container Level)

The backend can be configured via `application.properties` or overridden with environment variables:

| Property | Environment Variable | Default | Description |
| :--- | :--- | :--- | :--- |
| `stackit.sdk.service-account-key-path` | `STACKIT_SERVICE_ACCOUNT_KEY_PATH` | `/app/keys/scraper.json` | Internal container path where the service account key is mounted |
| `stackit.regions` | `STACKIT_REGIONS` | `eu01,eu02` | Comma-separated list of STACKIT regions to scrape for regional services |
| `stackit.discovery.cache-ttl` | `STACKIT_DISCOVERY_CACHE_TTL` | `10m` | TTL for cached Resource Manager project discovery snapshots |
| `stackit.storage.s3.endpoint-template` | `STACKIT_S3_ENDPOINT_TEMPLATE` | `https://object.storage.%s.onstackit.cloud` | Regional S3 data-plane endpoint template (`%s` is replaced by region, e.g. `eu01`) |
| `stackit.compute.schedule` | `STACKIT_COMPUTE_SCHEDULE` | `1h` | Schedule for Compute VM Scraper (`1h`, cron, or `off`) |
| `stackit.publicips.schedule` | `STACKIT_PUBLICIPS_SCHEDULE` | `1h` | Schedule for Public IP Scraper |
| `stackit.storage.schedule` | `STACKIT_STORAGE_SCHEDULE` | `1h` | Schedule for Object Storage Scraper |
| `stackit.vmdisks.schedule` | `STACKIT_VMDISKS_SCHEDULE` | `1h` | Schedule for VM Disk (Block Storage) Scraper |
| `stackit.network.schedule` | `STACKIT_NETWORK_SCHEDULE` | `1h` | Schedule for Load Balancer Scraper |
| `stackit.network-vpc.schedule` | `STACKIT_NETWORK_VPC_SCHEDULE` | `1h` | Schedule for Network VPC Scraper |
| `stackit.iam.schedule` | `STACKIT_IAM_SCHEDULE` | `1h` | Schedule for IAM Scraper |
| `stackit.dns.schedule` | `STACKIT_DNS_SCHEDULE` | `1h` | Schedule for DNS Zones & Record Sets Scraper |
| `stackit.database.schedule` | `STACKIT_DATABASE_SCHEDULE` | `1h` | Schedule for Managed Database Scraper (`1h`, cron, or `off`) |
| `stackit.billing.schedule` | `STACKIT_BILLING_SCHEDULE` | `1h` | Schedule for Cost & Billing Scraper |
| `stackit.ske.schedule` | `STACKIT_SKE_SCHEDULE` | `1h` | Schedule for SKE (Kubernetes) Scraper |
| `stackit.ske.delay` | `STACKIT_SKE_DELAY` | `5m` | Startup delay before initial SKE scrape (all 11 scrapers support `stackit.<service>.delay`, staggered `0s`–`5m`; see [backend/README.md](backend/README.md#configuration-properties--environment-variables)) |
| `stackit.ske.api-url` | `STACKIT_SKE_API_URL` | `https://ske.api.stackit.cloud` | Base URL for SKE v2 API |
| `stackit.billing.api-url` | `STACKIT_BILLING_API_URL` | `https://cost.api.stackit.cloud` | Base URL for Cost API v3 |
| `stackit.authorization.api-url` | `STACKIT_AUTHORIZATION_API_URL` | `https://authorization.api.stackit.cloud` | Base URL for IAM Authorization API |
| `stackit.service-account.api-url` | `STACKIT_SERVICE_ACCOUNT_API_URL` | `https://service-account.api.stackit.cloud` | Base URL for Service Account API |
| `stackit.dns.api-url` | `STACKIT_DNS_API_URL` | `https://dns.api.stackit.cloud` | Base URL for DNS API |
| `stackit.database.postgres-url` | `STACKIT_DATABASE_POSTGRES_URL` | `https://postgres-flex-service.api.stackit.cloud` | Base URL for PostgreSQL Flex API |
| `stackit.database.mongodb-url` | `STACKIT_DATABASE_MONGODB_URL` | `https://mongodb-flex-service.api.stackit.cloud` | Base URL for MongoDB Flex API |
| `stackit.database.opensearch-url` | `STACKIT_DATABASE_OPENSEARCH_URL` | `https://opensearch.api.stackit.cloud` | Base URL for OpenSearch API |
| `stackit.database.mariadb-url` | `STACKIT_DATABASE_MARIADB_URL` | `https://mariadb.api.stackit.cloud` | Base URL for MariaDB API |
| `stackit.database.sqlserver-url` | `STACKIT_DATABASE_SQLSERVER_URL` | `https://mssql-flex-service.api.stackit.cloud` | Base URL for SQL Server Flex API |
| `stackit.database.valkey-url` | `STACKIT_DATABASE_VALKEY_URL` | `https://valkey.api.stackit.cloud` | Base URL for Key-Value Store (Valkey) API |

#### Opt-In OIDC Authentication Variables

All `STACKIT_AUTH_*` settings are optional when `STACKIT_AUTH_ENABLED=false` (default). See [Authentication Setup Guide](docs/authentication.md) for the complete reference and provider examples (`keycloak`, `entra`, `cognito`, `generic`).

| Property | Env Variable | Default | Description |
| :--- | :--- | :--- | :--- |
| `stackit.auth.enabled` | `STACKIT_AUTH_ENABLED` | `false` | Enables OIDC authentication (`true` \| `false`) |
| `stackit.auth.provider` | `STACKIT_AUTH_PROVIDER` | `generic` | Provider preset (`generic`, `keycloak`, `entra`, `cognito`) |
| `stackit.auth.provider-name` | `STACKIT_AUTH_PROVIDER_NAME` | *(preset default)* | Display label shown on the login UI |
| `stackit.auth.issuer-url` | `STACKIT_AUTH_ISSUER_URL` | — | OIDC issuer URL (required when enabled) |
| `stackit.auth.client-id` | `STACKIT_AUTH_CLIENT_ID` | — | Registered OIDC Client ID (required when enabled) |
| `stackit.auth.client-secret` | `STACKIT_AUTH_CLIENT_SECRET` | — | OIDC Client Secret (optional for public PKCE clients) |
| `stackit.auth.scopes` | `STACKIT_AUTH_SCOPES` | `openid profile email` | Space-separated OIDC scopes |
| `stackit.auth.pkce-required` | `STACKIT_AUTH_PKCE_REQUIRED` | `true` | Enforce PKCE (`S256`) on Authorization Code Flow |
| `stackit.auth.verify-access-token` | `STACKIT_AUTH_VERIFY_ACCESS_TOKEN` | `false` (`entra`), `true` (others) | Verify JWT signature of access tokens in cookie sessions |
| `stackit.auth.end-session-url` | `STACKIT_AUTH_END_SESSION_URL` | *(discovered)* | Explicit RP-initiated logout URL (e.g. Amazon Cognito) |
| `stackit.auth.post-logout-uri-param` | `STACKIT_AUTH_POST_LOGOUT_URI_PARAM` | `logout_uri` (`cognito`), `post_logout_redirect_uri` (others) | Post-logout redirect query parameter name |
| `stackit.auth.session-secret` | `STACKIT_AUTH_SESSION_SECRET` | *(ephemeral random + WARN)* | `>= 32`-char secret for AES-GCM cookie encryption |
| `stackit.auth.cookie-secure` | `STACKIT_AUTH_COOKIE_SECURE` | `false` | Force `Secure` cookie flag (set `true` behind HTTPS) |
| `stackit.auth.public-url` | `STACKIT_AUTH_PUBLIC_URL` | *(derived)* | Optional explicit public base URL |
| `stackit.auth.idle-timeout-seconds` | `STACKIT_AUTH_IDLE_TIMEOUT_SECONDS` | `1800` | Frontend inactivity auto-logout timeout in seconds (`0` disables) |

---

## API Endpoints

### Authentication Endpoints (`/auth/*`)

- `GET /auth/me` — Always returns HTTP `200` with `{ authEnabled, authenticated, providerName, user, idleTimeoutSeconds }` so the SPA can inspect auth status, user identity, and inactivity timeout cleanly.
- `GET /auth/login?returnTo=/` — Protected route that triggers the OIDC Authorization Code + PKCE (`S256`) flow when unauthenticated and redirects (`303`) to a validated relative `returnTo` path afterward.
- `POST /auth/logout` — Terminates the local Quarkus OIDC cookie session (`OidcSession.logout()`) and returns `{ "logoutUrl": "..." }` pointing to the IdP end-session endpoint (or `/` when disabled/unavailable).

### Resource Endpoints (`/resources/*`)
When `STACKIT_AUTH_ENABLED=true`, all `/resources/**` and `/mcp` endpoints require an authenticated BFF session cookie or a valid `Authorization: Bearer <jwt>` header (returning JSON `401 Unauthorized` otherwise).

- `GET /resources?q={query}`: Retrieves resources and exact aggregations matching the search query. Capped at a maximum of 100 resource items for performance, returning a complete aggregation envelope:
  ```json
  {
    "resources": [
      {
        "id": "11111111-2222-3333-4444-555555555555",
        "resourceId": "11111111-2222-3333-4444-555555555555",
        "name": "app-vm-1",
        "type": "compute",
        "status": "ACTIVE",
        "region": "eu01",
        "projectId": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
        "projectName": "prod-platform",
        "tags": {
          "cost-center": "cc-100",
          "owner": "platform-team"
        },
        "data": {
          "machineType": "g1r.1d",
          "powerStatus": "RUNNING",
          "availabilityZone": "eu01-3",
          "bootVolumeId": "22222222-3333-4444-5555-666666666666",
          "attachedVolumes": ["22222222-3333-4444-5555-666666666666"],
          "ipAddresses": ["192.168.1.10", "198.51.100.5"]
        }
      }
    ],
    "totalCount": 1450,
    "typeAggregations": [
      { "key": "VMs", "count": 420 },
      { "key": "Public IPs", "count": 120 },
      { "key": "Buckets", "count": 300 },
      { "key": "VM Disks", "count": 210 },
      { "key": "Kubernetes Clusters", "count": 25 },
      { "key": "Databases", "count": 65 },
      { "key": "DNS Zones", "count": 40 },
      { "key": "DNS Record Sets", "count": 110 },
      { "key": "VPCs", "count": 50 },
      { "key": "Load Balancers", "count": 30 },
      { "key": "Invoices", "count": 30 },
      { "key": "IAM Policies", "count": 50 }
    ],
    "projectAggregations": [
      { "key": "prod-platform", "count": 850, "rawKey": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee" },
      { "key": "staging-apps", "count": 550, "rawKey": "bbbbbbbb-cccc-dddd-eeee-ffffffffffff" },
      { "key": "Global / No Project", "count": 50, "rawKey": "Global / No Project" }
    ],
    "regionAggregations": [
      { "key": "eu01 (Germany)", "count": 1100, "rawKey": "eu01" },
      { "key": "eu02 (Austria)", "count": 300, "rawKey": "eu02" },
      { "key": "global", "count": 50, "rawKey": "global" }
    ],
    "statusAggregations": [
      { "key": "ACTIVE", "count": 800 },
      { "key": "RUNNING", "count": 520 },
      { "key": "HEALTHY", "count": 70 },
      { "key": "HIBERNATED", "count": 10 },
      { "key": "DELETED", "count": 50 }
    ]
  }
  ```
- `GET /resources/{id}`: Retrieves details for a specific resource by UUID.
- `GET /resources/billing-summary`: Returns cached current-month expenses grouped by project and organization in EUR, populated by the scheduled `BillingResourceScraper`.
- `GET /resources/access-issues`: Returns consolidated access issues summary, Project × Resource Type status matrix, and active permission issue records with diagnostic error messages.

### MCP Endpoint (`POST /mcp`)
Stateless [Model Context Protocol](https://modelcontextprotocol.io) Streamable HTTP endpoint (JSON-RPC 2.0) for AI agents — read-only tools (`search_resources`, `get_resource`, `get_billing_summary`, `get_access_issues`) and skills (`resource-overview`, `billing-report`, `access-issues-report`) backed by the same `StackitResourceService` as `/resources/**`. Protected by the same OIDC authentication as `/resources/**`; unauthenticated `401`s carry a RFC 9728 `WWW-Authenticate: Bearer resource_metadata="..."` header. See [MCP Client & IdP Setup Guide](docs/mcp.md) and [ADR-0002](docs/adr/0002-mcp-streamable-http-server.md).

- `POST /mcp`: MCP Streamable HTTP transport — requests get a JSON `200` response, notifications get `202`, batches supported; `GET /mcp` returns `405` (no server-initiated SSE).

### OAuth 2.0 Protected Resource Metadata (RFC 9728)
Unauthenticated discovery endpoints so MCP clients can sign in via browser redirect + PKCE. They return `404` when `STACKIT_AUTH_ENABLED=false`, otherwise `200` JSON metadata (`resource`, `authorization_servers`, `scopes_supported`, `bearer_methods_supported`). Proxied to the backend like `/resources`.

- `GET /.well-known/oauth-protected-resource`: Protected resource metadata for the whole application.
- `GET /.well-known/oauth-protected-resource/mcp`: Protected resource metadata for the `/mcp` MCP endpoint (referenced by the `WWW-Authenticate` header on `/mcp` `401`s).

---

## Local Development & Testing

### Backend (Quarkus / Java 21)
```bash
cd backend
./mvnw test                  # Run unit and integration test suite
./mvnw quarkus:dev           # Run dev mode with hot reload (Dev UI at http://localhost:8080/q/dev)
```

### Frontend (Angular 21 / Vitest)
```bash
cd frontend
npm install --legacy-peer-deps
npm test -- --watch=false    # Run unit tests via Vitest
ng serve                     # Start development server on port 4200 (proxies backend to 8080)
```

---

## CI/CD & Automated Dependency Management

- **Automated Quality Gate (`ci.yml`)**: Every pull request and push to `main` runs full backend test suites (`./mvnw test`) and frontend production builds (`npm run build`).
- **Dependabot Minor/Patch Upgrades (`dependabot.yml`)**:
  - Scans Maven (`/backend`), npm (`/frontend`), Docker (`/docker`), and GitHub Actions (`/`) weekly on Mondays at 06:00 (`Europe/Vienna`).
  - Automatically suppresses breaking major upgrades (`ignore: semver-major`).
  - Groups non-breaking minor and patch updates into a single pull request per ecosystem.
- **Auto-Merge (`dependabot-auto-merge.yml`)**: Automatically approves and squash-merges minor/patch Dependabot PRs as soon as the CI quality gate passes.
- **Container Publishing (`publish-containers.yml`)**:
  - Builds and publishes `linux/amd64` container images (Backend via Quarkus Jib, Frontend via Docker Buildx) to GitHub Container Registry (`ghcr.io`) on pushes to `main`/`master`, `feat/**` (`edge` + `sha-<7>`), release tags `v*`, and `workflow_dispatch` (native `linux/arm64` multi-arch publishing is tracked in the Roadmap).
  - Tags release git tags (`vX.Y.Z`) with full SemVer patch (`X.Y.Z`), floating minor (`X.Y`), floating major (`X`), `latest`, and `edge`.
  - Injects standard OCI metadata labels (`version`, `revision`, `source`, `description`).

---

## Contributing

Contributions are welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) for local setup, coding/complexity standards, and pull request guidelines.

---

## Security

Please report security vulnerabilities privately as outlined in [SECURITY.md](SECURITY.md) rather than opening a public GitHub issue.

---

## License

This project is licensed under the **Apache License, Version 2.0**. See [LICENSE](LICENSE) for the full license text.

---

## Maintainer & Contact

Developed and maintained by **[Landvoigt IT](https://www.landvoigt-it.com)**.

For inquiries, enterprise consulting, feature requests, or custom STACKIT integrations:
- **Website**: [https://www.landvoigt-it.com](https://www.landvoigt-it.com)
- **Email**: [harald@landvoigt-it.com](mailto:harald@landvoigt-it.com)

