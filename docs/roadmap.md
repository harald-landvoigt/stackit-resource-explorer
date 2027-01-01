# Roadmap & Planned Capabilities

While **STACKIT Resource Explorer** provides automated discovery and real-time search across core STACKIT infrastructure, the following architectural and enterprise capabilities are planned for upcoming releases. Return to the [project README](../README.md) for a high-level overview.

---

## Planned Capabilities

- **Instance Profiles & Workload Identity (Zero Static Secrets)**:
  - Currently, the backend authenticates using a mounted service account JSON key file (`scraper.json`).
  - *Planned*: Support for STACKIT VM metadata service / instance profiles and SKE Workload Identity tokens, eliminating the need to generate, rotate, and mount static JSON key files.

- **User Authentication & Role-Based Access Control (OIDC / SSO / RBAC)**:
  - **OIDC Authentication (Implemented, Opt-In)**: Single-IdP OpenID Connect authentication (`STACKIT_AUTH_ENABLED=true`) protects the Angular dashboard, the `/resources/**` REST endpoints, and the `/mcp` MCP endpoint (see [Authentication Setup Guide](authentication.md)).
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
