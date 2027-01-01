# API Reference

Reference for the HTTP, MCP, and OAuth 2.0 discovery endpoints exposed by **STACKIT Resource Explorer**. Return to the [project README](../README.md) for a high-level overview.

---

## Authentication Endpoints (`/auth/*`)

- `GET /auth/me` — Always returns HTTP `200` with `{ authEnabled, authenticated, providerName, user, idleTimeoutSeconds }` so the SPA can inspect auth status, user identity, and inactivity timeout cleanly.
- `GET /auth/login?returnTo=/` — Protected route that triggers the OIDC Authorization Code + PKCE (`S256`) flow when unauthenticated and redirects (`303`) to a validated relative `returnTo` path afterward.
- `POST /auth/logout` — Terminates the local Quarkus OIDC cookie session (`OidcSession.logout()`) and returns `{ "logoutUrl": "..." }` pointing to the IdP end-session endpoint (or `/` when disabled/unavailable).

---

## Resource Endpoints (`/resources/*`)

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

---

## MCP Endpoint (`POST /mcp`)

Stateless [Model Context Protocol](https://modelcontextprotocol.io) Streamable HTTP endpoint (JSON-RPC 2.0) for AI agents — read-only tools (`search_resources`, `get_resource`, `get_billing_summary`, `get_access_issues`) and skills (`resource-overview`, `billing-report`, `access-issues-report`) backed by the same `StackitResourceService` as `/resources/**`. Protected by the same OIDC authentication as `/resources/**`; unauthenticated `401`s carry a RFC 9728 `WWW-Authenticate: Bearer resource_metadata="..."` header. See [MCP Client & IdP Setup Guide](mcp.md) and [ADR-0002](adr/0002-mcp-streamable-http-server.md).

- `POST /mcp`: MCP Streamable HTTP transport — requests get a JSON `200` response, notifications get `202`, batches supported; `GET /mcp` returns `405` (no server-initiated SSE).

---

## OAuth 2.0 Protected Resource Metadata (RFC 9728)

Unauthenticated discovery endpoints so MCP clients can sign in via browser redirect + PKCE. They return `404` when `STACKIT_AUTH_ENABLED=false`, otherwise `200` JSON metadata (`resource`, `authorization_servers`, `scopes_supported`, `bearer_methods_supported`). Proxied to the backend like `/resources`.

- `GET /.well-known/oauth-protected-resource`: Protected resource metadata for the whole application.
- `GET /.well-known/oauth-protected-resource/mcp`: Protected resource metadata for the `/mcp` MCP endpoint (referenced by the `WWW-Authenticate` header on `/mcp` `401`s).
