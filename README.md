# STACKIT Resource Explorer

[![CI Test & Build](https://github.com/harald-landvoigt/stackit-resource-explorer/actions/workflows/ci.yml/badge.svg)](https://github.com/harald-landvoigt/stackit-resource-explorer/actions/workflows/ci.yml)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
![Java 21 / Quarkus](https://img.shields.io/badge/Backend-Java_21_%2F_Quarkus-ff6f00)
![Angular 21](https://img.shields.io/badge/Frontend-Angular_21-dd0031)
[![Container Images](https://img.shields.io/badge/GHCR-Container_Images-181717)](https://github.com/harald-landvoigt/stackit-resource-explorer/pkgs/container/stackit-resource-explorer%2Fbackend)

A comprehensive resource discovery, cataloging, querying, and visual exploration platform designed for the **STACKIT** cloud hyperscaler.

The application consists of a high-performance **Quarkus (Java 21)** backend, an **Angular (Angular Material M3)** frontend with a modern black-and-orange theme, and a **PostgreSQL** relational database.

[Features](docs/features.md) · [Deployment](docs/deployment.md) · [IAM Permissions](docs/iam-permissions.md) · [API](docs/api.md) · [Authentication](docs/authentication.md) · [MCP](docs/mcp.md) · [Architecture](docs/architecture.md) · [Roadmap](docs/roadmap.md) · [Contributing](CONTRIBUTING.md)

> [!WARNING]
> **Early Project Status**: This project is in active, early-stage development. APIs, data schemas, and UI components may evolve rapidly. Built-in OIDC user authentication is **opt-in and disabled by default** (`STACKIT_AUTH_ENABLED=false`)—either enable OIDC authentication ([Authentication Guide](docs/authentication.md)) or deploy inside a trusted network / behind an authenticating reverse proxy (see [SECURITY.md](SECURITY.md)). Feedback, issues, and contributions are welcome!

---

## UI Preview

### 1. Unified Cloud Dashboard & Multi-Dimensional Aggregations
![STACKIT Resource Explorer - Unified Cloud Dashboard and Multi-Dimensional Aggregations](docs/assets/Screenshot-1.png)

### 2. Quick Filters & Real-Time Full-Text Search
![STACKIT Resource Explorer - Unattached Disks Quick Filter and Search](docs/assets/Screenshot-2.png)

### 3. Unattached Public IP Discovery & Soft-Delete Tracking
![STACKIT Resource Explorer - Unattached Public IP and Soft-Delete Tracking](docs/assets/Screenshot-3.png)

### 4. Access Issues & Project Access Matrix
![STACKIT Resource Explorer - Access Issues and Project Access Matrix](docs/assets/Screenshot-4.png)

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

For performance optimizations, Flyway migrations, and scraping standards, see [Architecture, Performance & Quality Standards](docs/architecture.md) and [Architecture Decision Records](docs/adr/README.md).

---

## Key Features

- **Multi-Project Discovery**: Automatically traverses the STACKIT organization and folder hierarchy with exhaustive pagination and soft-delete tracking.
- **Compute & Public IPs**: Catalogs VMs, availability zones, attachments, labels, append-only public IP history, and standalone attached/unattached floating public IPs.
- **Storage & S3 Security Audit**: Discovers Object Storage buckets with JIT S3 ACL/policy/compliance-lock auditing (`Public` / `Private` / `UNKNOWN`) and tracks block storage VM disks (including unattached/orphan volumes).
- **Networking & DNS**: Indexes VPC networks, application load balancers, DNS zones, and record sets correlated to cataloged VMs and public IPs.
- **IAM & Access Auditing**: Catalogs project members, service accounts, persistent S3 access keys, legacy `Token Flow` vs. `Key Flow` schemes, and per-project/region scraper access status.
- **Managed Databases & SKE Kubernetes**: Discovers PostgreSQL Flex, SQL Server Flex, MongoDB Flex, MariaDB, OpenSearch, Valkey, and read-only SKE clusters with node pool details and security posture findings.
- **Cost & Billing Summary**: Periodically scrapes current-month UTC expenses from the STACKIT Cost API v3 grouped by project and organization in EUR.
- **Interactive Web Dashboard**: Real-time PostgreSQL full-text search, multi-dimensional facet filters, security/FinOps quick filters, shareable deep-link URLs, billing view, and an Access Issues matrix.
- **MCP Server for AI Agents**: Exposes a stateless read-only [Model Context Protocol](https://modelcontextprotocol.io) endpoint (`POST /mcp`) with tools and prompts backed by the same database as the UI.
- **Opt-In OIDC Authentication**: Supports Keycloak, Microsoft Entra ID, Amazon Cognito, and Generic OIDC 1.0 providers via Quarkus BFF (`HYBRID` + PKCE `S256`) and Bearer JWTs.

See [Features & Supported Resources](docs/features.md) for the complete breakdown of scrapers, badges, filters, and metadata.

---

## Quickstart

Run the pre-built GHCR images with Docker Compose:

1. **Download the Docker Compose file**:
   ```bash
   curl -sSL -O https://raw.githubusercontent.com/harald-landvoigt/stackit-resource-explorer/main/docker/docker-compose.yml
   ```
2. **Provide your STACKIT service account key** (`scraper.json` in the same directory, or set `STACKIT_KEY_FILE` — see [Scraper IAM Permissions](docs/iam-permissions.md) for required roles):
   ```bash
   cp /path/to/your/sa-key.json ./scraper.json
   ```
3. **Start the stack**:
   ```bash
   docker compose up -d
   ```
   The dashboard is available at `http://localhost:8081` (configurable via `FRONTEND_PORT`).

For building from source, environment variable reference, local development, and CI/CD pipelines, see the [Deployment & Configuration Guide](docs/deployment.md).

---

## Documentation

| Document | Description |
| :--- | :--- |
| [Features & Supported Resources](docs/features.md) | Detailed breakdown of all scrapers, UI dashboard features, badges, and filters |
| [Deployment & Configuration Guide](docs/deployment.md) | Docker Compose (GHCR & source), environment variables, local dev, and CI/CD |
| [Scraper IAM Permissions](docs/iam-permissions.md) | Predefined roles, complete 137-permission custom role, and S3 audit permissions |
| [API Reference](docs/api.md) | `/auth/*`, `/resources/*` (with JSON example), `POST /mcp`, and RFC 9728 metadata |
| [Authentication Setup Guide (OIDC)](docs/authentication.md) | OIDC BFF setup for Keycloak, Entra ID, Cognito, and generic providers |
| [MCP Client & IdP Setup Guide](docs/mcp.md) | Connecting AI agents to `POST /mcp`, tools/skills reference, and IdP setup |
| [Architecture, Performance & Quality Standards](docs/architecture.md) | Component overview, SQL/concurrency optimizations, Flyway migrations, and logging standards |
| [Architecture Decision Records (ADRs)](docs/adr/README.md) | Formal records of key architectural decisions |
| [Roadmap & Planned Capabilities](docs/roadmap.md) | Upcoming features including Workload Identity, RBAC, exports, and ARM64 images |
| [Backend Documentation](backend/README.md) | Quarkus service internals, per-API pagination, and developer reference |
| [Frontend Documentation](frontend/README.md) | Angular 21 UI layout, design system, state management, and Vitest guide |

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
