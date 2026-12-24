# ADR-0002: MCP Server — Stateless Streamable HTTP (JSON-RPC 2.0) on `POST /mcp`

- **Status:** Accepted
- **Date:** 2026-12-24
- **Scope:** Machine-readable (AI agent) access to the cataloged resource data; read-only, same auth surface as the UI's REST API
- **Supersedes:** None (builds on [ADR-0001](0001-oidc-bff-authentication.md))

---

## Context & Problem Statement

AI coding agents and MCP-capable clients (Claude Code, VS Code, Cursor, Antigravity, ...) should be able to query the same STACKIT resource data that the Angular dashboard displays, without scraping HTML or holding STACKIT service-account credentials. The [Model Context Protocol (MCP)](https://modelcontextprotocol.io) is the emerging standard for exactly this. The design must satisfy:

1. **Read-Only Boundary**: The application's resource API is strictly read-only (mutation endpoints were eliminated; ingestion happens only via internal scheduled scrapers). Any agent-facing surface must preserve this boundary — no tool may mutate or delete resource data.
2. **Single Auth Surface**: The MCP endpoint exposes the same data as `/resources/**`, so it must be protected by the *same* authentication (`AuthRequestFilter` + Quarkus OIDC `HYBRID` mode: BFF cookie sessions for browsers, `Authorization: Bearer <jwt>` for programmatic clients) — no separate credential store or weaker "agent token".
3. **OAuth 2.1 Discoverability for MCP Clients**: MCP clients sign in via browser redirect + PKCE, not manually copied tokens. They discover *how* to sign in via [RFC 9728](https://datatracker.ietf.org/doc/html/rfc9728) protected-resource metadata advertised in a `WWW-Authenticate` header on `401` responses.
4. **Statelessness & Proxy Compatibility**: The backend runs behind Nginx / an Ingress with bounded header buffers and no sticky sessions; the transport must work without server-initiated streams or server-side session state for MCP calls.
5. **Shared Data Layer**: Tools must query the exact same PostgreSQL data (and the same `StackitResourceService`) as the UI, so agents and humans always see consistent results.

---

## Decision

We expose an **MCP Streamable HTTP server inside the Quarkus backend** at `POST /mcp`, implemented in the `mcp/` package (`McpController`, `McpServerService`, `McpToolService`, `McpPromptService`).

### 1. Transport: stateless Streamable HTTP, JSON-RPC 2.0, no SSE

- **`POST /mcp`** with `Content-Type: application/json` accepts a single JSON-RPC 2.0 message or a batch (JSON array).
  - Requests (with `id`) receive an `application/json` `200` response.
  - Notifications (`notifications/*`, no `id`) receive `202 Accepted` with no body.
  - `Accept` must include `application/json` (or `text/event-stream` / `*/*`); otherwise `406`.
- **No server-initiated SSE stream**: `GET /mcp` is answered with `405` by the JAX-RS runtime. All tools are synchronous request/response, so a server→client stream is unnecessary today.
- **Protocol version negotiation**: `initialize` accepts `2024-11-05`, `2025-03-26`, and `2025-06-18` and echoes the client's version when supported, otherwise falls back to the server's `2025-06-18`.
- **Error model**: JSON-RPC error codes `-32600` (invalid request), `-32601` (method not found), `-32602` (invalid params), `-32603` (internal error); domain failures (e.g. unknown resource UUID) are returned as MCP tool results with `isError: true` instead of protocol errors.

### 2. Capabilities: read-only tools & skills backed by `StackitResourceService`

- **Tools** (`tools/list`, `tools/call`) — every tool delegates to the same `StackitResourceService` used by the `/resources` REST endpoint:

  | Tool | Arguments | Maps to |
  | :--- | :--- | :--- |
  | `search_resources` | `q` (optional, max 256 chars) | `GET /resources?q=...` (up to 100 results + type/region/status/project aggregations) |
  | `get_resource` | `id` (UUID, required) | `GET /resources/{id}` |
  | `get_billing_summary` | — | `GET /resources/billing-summary` |
  | `get_access_issues` | — | `GET /resources/access-issues` |

- **Skills** (`prompts/list`, `prompts/get`): `resource-overview`, `billing-report`, `access-issues-report` — reusable prompt templates instructing the agent which tool to call.
- Tool results carry both human-readable `content` (text) and machine-readable `structuredContent`.

### 3. Auth parity via `AuthRequestFilter` + RFC 9728 discovery

- `AuthRequestFilter` protects **`/mcp` exactly like `/resources/**`**: when `STACKIT_AUTH_ENABLED=true`, unauthenticated requests get JSON `401 {"error":"Authentication required"}`; BFF cookie sessions and `Authorization: Bearer <jwt>` are both accepted (`ApplicationType.HYBRID`). When auth is disabled, `/mcp` is open like the rest of the app (trusted-network deployment model, see [SECURITY.md](../../SECURITY.md)).
- Unauthenticated `/mcp` `401`s additionally carry (RFC 9728):

  ```http
  WWW-Authenticate: Bearer resource_metadata="<public-base-url>/.well-known/oauth-protected-resource/mcp"
  ```

  (`/resources/**` responses are unchanged.)
- **Unauthenticated discovery endpoints** `GET /.well-known/oauth-protected-resource` and `GET /.well-known/oauth-protected-resource/mcp` (`ProtectedResourceMetadataController`) return `404` when `STACKIT_AUTH_ENABLED=false`, otherwise `200` JSON with `resource`, `authorization_servers`, `scopes_supported`, and `bearer_methods_supported: ["header"]`. `resource` is derived from the public base URL (`STACKIT_AUTH_PUBLIC_URL`, or `X-Forwarded-Host`/`X-Forwarded-Proto` via `ExternalBaseUrlResolver`) plus the path suffix; `authorization_servers` prefers the browser-reachable `issuer` from the IdP's OIDC discovery metadata and falls back to `STACKIT_AUTH_ISSUER_URL`.
- **Proxy routing**: [docker/nginx.conf](../../docker/nginx.conf) and [frontend/proxy.conf.json](../../frontend/proxy.conf.json) forward `/mcp` and `/.well-known/oauth-protected-resource` to the backend exactly like `/resources`.

### 4. Client onboarding: DCR or pre-registered public PKCE clients

MCP clients authenticate with the configured IdP using the **Authorization Code Flow + PKCE (`S256`)** (enforced via `STACKIT_AUTH_PKCE_REQUIRED=true`):

- **Preferred**: the IdP supports **Dynamic Client Registration (RFC 7591)**, so MCP clients register themselves automatically during sign-in.
- **Fallback**: if the IdP has no DCR endpoint, operators pre-register a **public client** (no client secret, PKCE required) per MCP client with a loopback redirect URI such as `http://localhost:<port>/callback`.

The application itself never stores client secrets for MCP clients; it only validates Bearer JWTs issued by the IdP (hybrid mode), keeping the auth surface identical to the REST API.

---

## Alternatives Considered

1. **Legacy HTTP+SSE transport (standalone `GET /sse` stream + `POST /messages`)**
   - *Rejected*: requires a long-lived server-initiated stream per client, which fights with proxy buffering/timeouts and stateless horizontal scaling; the Streamable HTTP JSON-RPC mode covers our synchronous tool calls with plain `POST` requests.
2. **Separate MCP gateway / sidecar service**
   - *Rejected*: would duplicate the auth filter, OIDC hybrid identity validation, proxy wiring, and deployment topology; embedding the endpoint in the Quarkus backend reuses `AuthRequestFilter`, `SecurityIdentity`, and `StackitResourceService` directly.
3. **Write or admin tools over MCP (e.g. trigger scrapers, delete resources)**
   - *Rejected*: violates the strictly read-only resource API boundary; ingestion remains exclusively with the internal scheduled scrapers.
4. **App-managed client registration or shared "agent API key"**
   - *Rejected*: introduces a second credential system outside the IdP; RFC 9728 discovery + DCR/pre-registered public PKCE clients keeps a single authorization server and standard MCP client sign-in.

---

## Consequences & Mitigations

### Positive
- AI agents query exactly the same data as the UI through one shared service layer, with a hard read-only guarantee enforced by the tool catalog.
- One auth surface: `/mcp` and `/resources/**` share `AuthRequestFilter` and the Quarkus OIDC hybrid pipeline — enabling auth (`STACKIT_AUTH_ENABLED=true`) protects both with zero extra configuration.
- Standard RFC 9728 discovery lets MCP clients sign in via browser + PKCE automatically (`WWW-Authenticate` → `/.well-known/oauth-protected-resource/mcp` → IdP), no manually copied tokens.
- Stateless JSON-RPC transport scales horizontally and works through Nginx/Ingress without sticky sessions or SSE buffering.

### Trade-Offs & Mitigations
- **No SSE / server push**: if future features need server-initiated messages (e.g. scrape-completed notifications), the Streamable HTTP transport can add an optional `GET` stream later without breaking JSON-RPC clients. *Mitigation*: `GET /mcp` returns a clear `405` today.
- **Large JSON-RPC payloads**: tool results (up to 100 resources with full detail data) can produce multi-KB JSON bodies. *Mitigation*: search results are capped at 100 items and queries at 256 characters (same limits as the REST API); Nginx proxy buffers are sized like `/auth` and `/resources` (`proxy_buffer_size 16k`, `proxy_buffers 4 32k`).
- **`Accept` header strictness**: clients that send only `Accept: text/event-stream` without `application/json` get `406`. *Mitigation*: the controller accepts `text/event-stream` and `*/*` as well, matching common MCP client behavior.
- **Discovery endpoint is unauthenticated**: `/.well-known/oauth-protected-resource[/mcp]` serves only static metadata (resource URL, authorization servers, scopes) — never resource data — and returns `404` when auth is disabled. *Mitigation*: keep it proxied to the backend and never cache it with stale issuer values; `ExternalBaseUrlResolver` recomputes the public base URL per request.

---

## References

- `backend/.../mcp/McpController.java`, `McpServerService.java`, `McpToolService.java`, `McpPromptService.java` — transport, protocol dispatch, tools, skills
- `backend/.../auth/AuthRequestFilter.java` — `/mcp` + `/resources/**` protection and RFC 9728 `WWW-Authenticate` header
- `backend/.../auth/ProtectedResourceMetadataController.java`, `ExternalBaseUrlResolver.java` — `/.well-known/oauth-protected-resource[/mcp]` metadata
- [docs/mcp.md](../mcp.md) — MCP client & IdP setup guide
- [docs/authentication.md](../authentication.md#mcp-client-sign-in-via-oauth-21-discovery-rfc-9728) — PKCE / DCR requirements
- [backend/README.md](../../backend/README.md#mcp-server) — endpoint contract with curl examples
- [docker/nginx.conf](../../docker/nginx.conf), [frontend/proxy.conf.json](../../frontend/proxy.conf.json) — proxy routing
- [MCP Specification — Streamable HTTP transport](https://modelcontextprotocol.io/specification/2025-06-18/basic/transports), [RFC 9728](https://datatracker.ietf.org/doc/html/rfc9728), [RFC 7591 (Dynamic Client Registration)](https://datatracker.ietf.org/doc/html/rfc7591)
