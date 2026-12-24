# MCP Client & IdP Setup Guide

STACKIT Resource Explorer exposes an **MCP (Model Context Protocol) server** at `POST /mcp` so AI agents (Claude Code, VS Code, Cursor, Antigravity, ...) can query the same cataloged resource data as the web UI. The endpoint is a **stateless Streamable HTTP** transport (JSON-RPC 2.0) — see [ADR-0002](adr/0002-mcp-streamable-http-server.md) for the architectural decisions.

- **Endpoint**: `POST /mcp` (proxied by `docker/nginx.conf` and `frontend/proxy.conf.json`, exactly like `/resources`)
- **Transport**: `Content-Type: application/json`, `Accept: application/json, text/event-stream`. Requests get a JSON `200` response, notifications get `202`, batches (JSON arrays) are supported. `GET /mcp` returns `405` (no server-initiated SSE stream).
- **Protocol versions**: `2024-11-05`, `2025-03-26`, `2025-06-18` are negotiated in `initialize`.
- **Authentication**: identical to the REST API — when `STACKIT_AUTH_ENABLED=true`, `AuthRequestFilter` protects `/mcp` (JSON `401` when unauthenticated); BFF cookie sessions and `Authorization: Bearer <jwt>` are both accepted.

### Server URLs

| Deployment | MCP endpoint URL |
| :--- | :--- |
| Docker Compose (`docker/docker-compose.yml`, Nginx frontend) | `http://localhost:8081/mcp` |
| Local backend only (`./mvnw quarkus:dev`) | `http://localhost:8080/mcp` |
| Frontend dev server (`ng serve`, via `frontend/proxy.conf.json`) | `http://localhost:4200/mcp` |
| Production (reverse proxy / Ingress) | `https://<your-host>/mcp` |

---

## Tools & Skills

### Tools (`tools/list` / `tools/call`)

All tools are **read-only** and backed by the same `StackitResourceService` as the `/resources` REST endpoint used by the UI:

| Tool | Arguments | Description |
| :--- | :--- | :--- |
| `search_resources` | `q` (optional string, max 256 chars) | Full-text search over stored resources (PostgreSQL FTS). Returns up to 100 resources plus aggregations by type, region, status, and project. Omit `q` to list the most recently discovered resources. |
| `get_resource` | `id` (required UUID) | Full detail of a single stored resource, including tags and metadata. |
| `get_billing_summary` | — | Current-month billing summary per project and organization (EUR). |
| `get_access_issues` | — | Consolidated access-issues audit report (summary, project × resource-type matrix, detailed issues). |

Tool results include both `content` (text) and `structuredContent` (machine-readable JSON). Domain errors (e.g. unknown UUID) come back as `isError: true` results; protocol errors use JSON-RPC codes `-32600`/`-32601`/`-32602`/`-32603`.

### Skills (`prompts/list` / `prompts/get`)

Reusable prompt templates that instruct the agent which tool to call:

| Skill | Purpose |
| :--- | :--- |
| `resource-overview` | Summarize the discovered STACKIT landscape via `search_resources` |
| `billing-report` | Report current-month costs via `get_billing_summary` |
| `access-issues-report` | Report scraper permission issues via `get_access_issues` |

---

## Quick Test with curl

```bash
# 1. Initialize (protocol negotiation)
curl -s -X POST http://localhost:8080/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"agent","version":"1.0"}}}'

# 2. List available tools
curl -s -X POST http://localhost:8080/mcp \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'

# 3. Call a tool
curl -s -X POST http://localhost:8080/mcp \
  -H 'Content-Type: application/json' -H 'Accept: application/json' \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"search_resources","arguments":{"q":"unattached vmdisks"}}}'
```

When `STACKIT_AUTH_ENABLED=true`, add `-H "Authorization: Bearer $ACCESS_TOKEN"` to each call (see [Programmatic API Access](authentication.md#programmatic-api-access-authorization-bearer)).

---

## Connecting MCP Clients

Any MCP client that supports the **Streamable HTTP** transport can connect by adding a server entry pointing at the explorer's `/mcp` URL, e.g.:

```json
{
  "mcpServers": {
    "stackit-resource-explorer": {
      "type": "http",
      "url": "https://<your-host>/mcp"
    }
  }
}
```

Refer to your client's documentation (Claude Code `claude mcp add --transport http ...`, VS Code `mcp.json`, Cursor, Antigravity, ...) for the exact configuration syntax. The server is stateless, so no session setup beyond `initialize` is required.

### Client configuration examples

**Antigravity** (`~/.gemini/antigravity/mcp_config.json`) — pin the shared public client via `oauth.clientId`:

```json
{
  "mcpServers": {
    "stackit-resource-explorer": {
      "serverUrl": "http://localhost:8081/mcp",
      "oauth": { "clientId": "mcp" }
    }
  }
}
```

**Claude Code** (CLI):

```bash
claude mcp add --transport http --client-id mcp stackit-resource-explorer http://localhost:8081/mcp
```

**Mistral Vibe** (`~/.vibe/config.toml`):

```toml
[[mcp_servers]]
name = "stackit-resource-explorer"
transport = "http"
url = "http://localhost:8081/mcp"

[mcp_servers.auth]
type = "oauth"
client_id = "mcp"
```

(With `type = "oauth"`, Vibe runs the Authorization Code + PKCE flow on its built-in loopback listener at `http://127.0.0.1:47823/callback` — see the Keycloak redirect-URI notes below.)

### Option A: Sign in via OAuth 2.1 browser flow (recommended when auth is enabled)

When `STACKIT_AUTH_ENABLED=true`, MCP clients can sign in automatically — no manually copied tokens:

1. The client sends an unauthenticated `POST /mcp` and receives `401` with:

   ```http
   WWW-Authenticate: Bearer resource_metadata="https://<your-host>/.well-known/oauth-protected-resource/mcp"
   ```

2. The client fetches the **unauthenticated** RFC 9728 metadata from
   `GET /.well-known/oauth-protected-resource` (or the `/mcp`-suffixed variant):

   ```json
   {
     "resource": "https://<your-host>/mcp",
     "authorization_servers": ["https://sso.example.com/realms/<your-realm>"],
     "scopes_supported": ["openid", "profile", "email"],
     "bearer_methods_supported": ["header"]
   }
   ```

   (`404` when `STACKIT_AUTH_ENABLED=false`. `authorization_servers` prefers the browser-reachable `issuer` from the IdP's OIDC discovery metadata, falling back to `STACKIT_AUTH_ISSUER_URL`.)

3. The client registers itself at the IdP and completes the **Authorization Code Flow with PKCE (`S256`)** via browser redirect, then retries `POST /mcp` with the resulting Bearer token.

See [Authentication Setup Guide — MCP Client Sign-In](authentication.md#mcp-client-sign-in-via-oauth-21-discovery-rfc-9728) for the full flow.

### Option B: Pre-obtained Bearer JWT

For automation, obtain a JWT from your IdP (client-credentials or a personal access token, depending on your IdP policy) and configure the client to send it as a header:

```json
{
  "mcpServers": {
    "stackit-resource-explorer": {
      "type": "http",
      "url": "https://<your-host>/mcp",
      "headers": { "Authorization": "Bearer <jwt>" }
    }
  }
}
```

---

## IdP Requirements for MCP Clients

The configured OIDC IdP (see [docs/authentication.md](authentication.md)) must support:

1. **PKCE (`S256`) on the Authorization Code Flow** — enforced by the explorer (`STACKIT_AUTH_PKCE_REQUIRED=true`).
2. **Dynamic Client Registration (RFC 7591)** — *preferred*, so MCP clients can register themselves automatically during sign-in (Keycloak, Auth0, Okta, Entra ID and most modern IdPs support DCR or an equivalent).
3. **If the IdP has no DCR endpoint**: pre-register a **public client** per MCP client (no client secret, PKCE required) with RFC 8252 port-less loopback redirect URIs such as `http://127.0.0.1/callback` / `http://localhost/callback` (see the Keycloak notes below), as required by the MCP OAuth flow.

### Keycloak gotchas: DCR & redirect URIs

- **Anonymous Dynamic Client Registration is rejected by default**: Keycloak's default **Trusted Hosts** policy for the anonymous client-registration endpoint answers DCR attempts with `403 insufficient_scope`. The recommended setup on Keycloak is therefore to skip DCR and create one shared **public PKCE (`S256`) client** in the realm — e.g. client ID `mcp` with **Client authentication OFF** — and point every MCP client at that `client_id` (see the examples above).
- **No port wildcards in redirect URIs**: Keycloak does not allow entries like `http://localhost:<port>/callback`. Register the RFC 8252 **port-less loopback** URIs `http://127.0.0.1/callback` and `http://localhost/callback` instead, plus fixed callbacks where a client needs them — e.g. `https://antigravity.google/oauth-callback` (Antigravity) and `http://127.0.0.1:47823/callback` (Mistral Vibe).

> [!NOTE]
> The explorer never stores MCP client secrets — it only validates Bearer JWTs issued by your IdP, exactly like the `/resources/**` REST API (Quarkus OIDC `HYBRID` mode).

---

## Deployment Notes

- **Reverse proxy**: `docker/nginx.conf` and `frontend/proxy.conf.json` already forward `POST /mcp` and `GET /.well-known/oauth-protected-resource[/mcp]` to the backend. On a custom Ingress, route both paths to the backend like `/auth` and `/resources`, and keep the large-header buffer sizing (`proxy_buffer_size 16k`, `proxy_buffers 4 32k`) — see the [Production Deployment Checklist](authentication.md#production-deployment-checklist).
- **Auth disabled** (`STACKIT_AUTH_ENABLED=false`, default): `/mcp` is open like the rest of the app — deploy only inside a trusted network / behind an authenticating reverse proxy (see [SECURITY.md](../SECURITY.md)). The discovery endpoints return `404` in this mode.
- **Read-only guarantee**: MCP tools can only read the explorer database; ingestion happens exclusively through the internal scheduled scrapers.
