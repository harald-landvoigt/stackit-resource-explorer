# Authentication Setup Guide (OIDC)

STACKIT Resource Explorer supports optional **OpenID Connect (OIDC)** authentication using a Quarkus Backend-for-Frontend (`ApplicationType.HYBRID` + PKCE `S256`) architecture (see [ADR-0001](adr/0001-oidc-bff-authentication.md)).

- **Disabled by default**: Set `STACKIT_AUTH_ENABLED=true` to require sign-in across the Angular dashboard, the `/resources/**` REST endpoints, and the `/mcp` MCP endpoint (the MCP server exposes the same stored resource data to AI agents, so it is protected identically).
- **Single IdP per deployment**: Configure one active provider via environment variables using built-in presets (`keycloak`, `entra`, `cognito`, `generic`).
- **Authentication-only scope**: Any authenticated user has full read access to discovered resources, billing summaries, and access issues (role-based access control remains on the roadmap).

---

## Configuration Reference

| Environment Variable | Default | Description |
| :--- | :--- | :--- |
| `STACKIT_AUTH_ENABLED` | `false` | Enables OIDC authentication (`true` \| `false`) |
| `STACKIT_AUTH_PROVIDER` | `generic` | Provider preset: `generic`, `keycloak`, `entra`, or `cognito` |
| `STACKIT_AUTH_PROVIDER_NAME` | *(preset default)* | Display label shown on the login button |
| `STACKIT_AUTH_ISSUER_URL` | *(required when enabled)* | OIDC issuer base URL providing `/.well-known/openid-configuration` |
| `STACKIT_AUTH_CLIENT_ID` | *(required when enabled)* | Registered OIDC Client ID |
| `STACKIT_AUTH_CLIENT_SECRET` | *(empty)* | OIDC Client Secret (optional for public PKCE clients) |
| `STACKIT_AUTH_SCOPES` | `openid profile email` | Space-separated OIDC scopes requested during login |
| `STACKIT_AUTH_PKCE_REQUIRED` | `true` | Enforce PKCE (`S256`) on Authorization Code Flow |
| `STACKIT_AUTH_VERIFY_ACCESS_TOKEN` | `false` (`entra`), `true` (others) | Override JWT signature verification of access tokens in cookie sessions |
| `STACKIT_AUTH_END_SESSION_URL` | *(discovered)* | Explicit RP-initiated logout URL (used by Amazon Cognito Hosted UI) |
| `STACKIT_AUTH_POST_LOGOUT_URI_PARAM` | `logout_uri` (`cognito`), `post_logout_redirect_uri` (others) | Query parameter name used for post-logout redirect |
| `STACKIT_AUTH_SESSION_SECRET` | *(ephemeral random + `WARN`)* | `>= 32`-character secret used for AES-GCM session cookie encryption |
| `STACKIT_AUTH_COOKIE_SECURE` | `false` | Force `Secure` cookie flag (set `true` behind HTTPS) |
| `STACKIT_AUTH_PUBLIC_URL` | *(derived from proxy headers)* | Optional explicit public base URL (e.g. `https://explorer.example.com`) |
| `STACKIT_AUTH_IDLE_TIMEOUT_SECONDS` | `1800` | Frontend inactivity auto-logout timeout in seconds (`0` disables) |

### Callback & Post-Logout URLs

Register the following URLs in your Identity Provider:

- **Redirect / Callback URI**: `https://<your-host>/auth/callback` (or `http://localhost:8081/auth/callback` for local Docker Compose)
- **Post-Logout Redirect URI**: `https://<your-host>/` (or `http://localhost:8081/`)

---

## Provider Guides

### 1. Keycloak

#### Local Dev Quickstart (Pre-Seeded Keycloak Container)
Run the included Keycloak development overlay from `docker/`:

```bash
cd docker
docker compose -f docker-compose.yml -f docker-compose.override.yml -f docker-compose.keycloak.yml up --build
```

- Web Dashboard: `http://localhost:8081`
- Test User: `explorer` / `explorer`
- Keycloak Admin Console: `http://localhost:8180` (`admin` / `admin`, realm `stackit-explorer` imported from [docker/keycloak/realm-stackit-explorer.json](../docker/keycloak/realm-stackit-explorer.json))

#### Production Keycloak Settings
1. Create a confidential OpenID Connect client with **Standard Flow** and **PKCE (`S256`)** enabled.
2. Add Valid Redirect URI `https://<your-host>/auth/callback` and Valid Post Logout Redirect URI `https://<your-host>/`.
3. Configure environment variables:

```env
STACKIT_AUTH_ENABLED=true
STACKIT_AUTH_PROVIDER=keycloak
STACKIT_AUTH_ISSUER_URL=https://sso.example.com/realms/<your-realm>
STACKIT_AUTH_CLIENT_ID=resource-explorer
STACKIT_AUTH_CLIENT_SECRET=<your-client-secret>
STACKIT_AUTH_SESSION_SECRET=<at-least-32-random-characters>
STACKIT_AUTH_COOKIE_SECURE=true
```

---

### 2. Microsoft Entra ID

1. In the Azure Portal, open **Microsoft Entra ID → App registrations → New registration**.
2. Add a **Web** Redirect URI: `https://<your-host>/auth/callback`.
3. Under **Authentication → Front-channel logout URL** (or Redirect URIs), allow `https://<your-host>/`.
4. Create a Client Secret under **Certificates & secrets**.
5. Configure environment variables:

```env
STACKIT_AUTH_ENABLED=true
STACKIT_AUTH_PROVIDER=entra
STACKIT_AUTH_ISSUER_URL=https://login.microsoftonline.com/<tenant-id>/v2.0
STACKIT_AUTH_CLIENT_ID=<application-client-id>
STACKIT_AUTH_CLIENT_SECRET=<client-secret>
STACKIT_AUTH_SESSION_SECRET=<at-least-32-random-characters>
STACKIT_AUTH_COOKIE_SECURE=true
```

> [!NOTE]
> Microsoft Graph-scoped default access tokens are signed for Microsoft Graph rather than third-party audiences. The `entra` preset sets `verify-access-token=false` by default so Quarkus BFF sessions validate the signed OIDC ID token cleanly. If you expose a custom `api://` scope and validate Bearer JWTs on API calls, set `STACKIT_AUTH_VERIFY_ACCESS_TOKEN=true`.

---

### 3. Amazon Cognito User Pool (and AWS IAM Identity Center Bridge)

> [!IMPORTANT]
> AWS IAM Identity Center does not expose a generic public OIDC `/.well-known/openid-configuration` + client secret for arbitrary custom web apps. To authenticate AWS IAM Identity Center users, federate IAM Identity Center into an **Amazon Cognito User Pool** as a SAML 2.0 Identity Provider and connect STACKIT Resource Explorer to Cognito via OIDC.

#### Cognito Setup Steps
1. Create (or reuse) an **Amazon Cognito User Pool** and configure a **Cognito Hosted UI domain** (e.g., `https://my-org.auth.eu-central-1.amazoncognito.com`).
2. *(Optional for AWS IAM Identity Center)* In AWS IAM Identity Center, add a **Customer managed SAML 2.0 application**, then add it as a **SAML Identity Provider** in your Cognito User Pool.
3. Create a **Confidential App Client** in Cognito with:
   - **Allowed callback URLs**: `https://<your-host>/auth/callback`
   - **Allowed sign-out URLs**: `https://<your-host>/`
   - **OAuth 2.0 grant types**: `Authorization code grant`
   - **OpenID Connect scopes**: `openid`, `profile`, `email`
4. Configure environment variables:

```env
STACKIT_AUTH_ENABLED=true
STACKIT_AUTH_PROVIDER=cognito
STACKIT_AUTH_ISSUER_URL=https://cognito-idp.<aws-region>.amazonaws.com/<user-pool-id>
STACKIT_AUTH_CLIENT_ID=<cognito-app-client-id>
STACKIT_AUTH_CLIENT_SECRET=<cognito-app-client-secret>
STACKIT_AUTH_END_SESSION_URL=https://<your-domain>.auth.<aws-region>.amazoncognito.com/logout
STACKIT_AUTH_SESSION_SECRET=<at-least-32-random-characters>
STACKIT_AUTH_COOKIE_SECURE=true
```

*(The `cognito` preset automatically sends `logout_uri` and `client_id` to Cognito's `/logout` endpoint.)*

---

### 4. Generic OIDC 1.0 Provider (Okta, Authentik, Dex, Auth0, etc.)

Any OIDC-compliant provider exposing `/.well-known/openid-configuration` works with `STACKIT_AUTH_PROVIDER=generic`:

```env
STACKIT_AUTH_ENABLED=true
STACKIT_AUTH_PROVIDER=generic
STACKIT_AUTH_PROVIDER_NAME=Corporate SSO
STACKIT_AUTH_ISSUER_URL=https://idp.example.com
STACKIT_AUTH_CLIENT_ID=<client-id>
STACKIT_AUTH_CLIENT_SECRET=<client-secret>
STACKIT_AUTH_SESSION_SECRET=<at-least-32-random-characters>
STACKIT_AUTH_COOKIE_SECURE=true
```

---

## Programmatic API Access (`Authorization: Bearer`)

Because Quarkus OIDC runs in `ApplicationType.HYBRID` mode, CLI scripts and automation clients can also call `/resources/**` directly using a valid JWT signed by your configured IdP:

```bash
curl -H "Authorization: Bearer $ACCESS_TOKEN" https://<your-host>/resources
```

---

## MCP Client Sign-In via OAuth 2.1 Discovery (RFC 9728)

When `STACKIT_AUTH_ENABLED=true`, the MCP endpoint advertises itself as an OAuth 2.0 Protected Resource ([RFC 9728](https://datatracker.ietf.org/doc/html/rfc9728)) so MCP clients (Antigravity, Claude Code, VS Code, Cursor, ...) can sign in automatically via **browser redirect + PKCE** instead of requiring manually copied, short-lived Bearer JWTs. See [docs/mcp.md](mcp.md) for the full MCP client & IdP setup guide (tools, skills, client configuration examples):

- Unauthenticated requests to `/mcp` return `401` with an additional header (responses for `/resources/**` are unchanged):

  ```http
  WWW-Authenticate: Bearer resource_metadata="https://<your-host>/.well-known/oauth-protected-resource/mcp"
  ```

- `GET /.well-known/oauth-protected-resource` and `GET /.well-known/oauth-protected-resource/mcp` are **unauthenticated** (proxied to the backend by `docker/nginx.conf` and `frontend/proxy.conf.json`). They return `404` when `STACKIT_AUTH_ENABLED=false`, otherwise `200` JSON:

  ```json
  {
    "resource": "https://<your-host>/mcp",
    "authorization_servers": ["https://sso.example.com/realms/<your-realm>"],
    "scopes_supported": ["openid", "profile", "email"],
    "bearer_methods_supported": ["header"]
  }
  ```

  - `resource` is derived from the public base URL (`STACKIT_AUTH_PUBLIC_URL`, or `X-Forwarded-Host` / `X-Forwarded-Proto` behind the reverse proxy) plus the path suffix (`/mcp` for the suffixed endpoint).
  - `authorization_servers` prefers the browser-reachable `issuer` from the IdP's OIDC discovery metadata — e.g. `http://localhost:8180/...` in local Docker Compose instead of the internal `http://keycloak:8180/...` — and falls back to `STACKIT_AUTH_ISSUER_URL`.

**IdP requirements for MCP clients**: the IdP must support **PKCE (`S256`)** on the Authorization Code Flow (enforced via `STACKIT_AUTH_PKCE_REQUIRED=true`) and should support **Dynamic Client Registration (RFC 7591)** so MCP clients can register themselves automatically at sign-in. If the IdP has no DCR endpoint, pre-register a **public client** (no client secret, PKCE required) per MCP client with a loopback redirect URI such as `http://localhost:<port>/callback`.

---

## Diagnostics & Observability

When `STACKIT_AUTH_ENABLED=true`, the backend emits structured, secret-safe OIDC diagnostics to help troubleshoot IdP connectivity:

- **Startup Discovery Reachability Check** (`OidcStartupReachabilityCheck`): On startup, performs a non-fatal 5-second probe of `<STACKIT_AUTH_ISSUER_URL>/.well-known/openid-configuration`, verifying HTTP `200`, required endpoints (`authorization_endpoint`, `token_endpoint`, `jwks_uri`), and issuer alignment. Logs `INFO` on success and `WARN` on network failure, incomplete metadata, or issuer mismatch without failing application startup.
- **Sanitized IdP Communication & Lifecycle Logging** (`OidcCommunicationLogger`): Logs back-channel OIDC requests/responses (`method`, URL with query/fragment stripped, `grantType`, HTTP status, duration) and Quarkus OIDC `SecurityEvent` lifecycle events (`OIDC_LOGIN`, `OIDC_SESSION_REFRESHED`, `OIDC_LOGOUT`, `OIDC_SERVER_NOT_AVAILABLE`, etc.) without exposing client secrets, authorization codes, or raw JWTs.

---

## Production Deployment Checklist

- **HTTPS & Secure Cookies**: Terminate TLS at your Ingress or reverse proxy and set `STACKIT_AUTH_COOKIE_SECURE=true`.
- **Persistent Session Secret**: Always configure `STACKIT_AUTH_SESSION_SECRET` (`>= 32` random characters). Without it, Quarkus generates an ephemeral key on startup, invalidating user sessions on container restarts or across multiple backend replicas.
- **Idle Session Timeout**: Adjust `STACKIT_AUTH_IDLE_TIMEOUT_SECONDS` (default `1800` seconds / 30 minutes; set `0` to disable client-side inactivity auto-logout) to align with your organization's session policy.
- **Proxy Headers**: Ensure your external proxy preserves `Host`, `X-Forwarded-Proto`, and `X-Forwarded-Host` (or set `STACKIT_AUTH_PUBLIC_URL=https://<your-host>`).
- **Large Token Headers**: [docker/nginx.conf](../docker/nginx.conf) configures `proxy_buffer_size 16k` and `proxy_buffers 4 32k` for `/auth`, `/resources`, and `/mcp`; match these buffer sizes on any upstream ingress controller.
- **MCP & Discovery Endpoints**: Ensure your external proxy forwards **`POST /mcp`** and **`GET /.well-known/oauth-protected-resource`** (and the `/mcp`-suffixed variant) to the backend alongside `/auth` and `/resources` — `docker/nginx.conf` and `frontend/proxy.conf.json` already do this. These paths must also be covered by the large-header buffer sizing above, because MCP `initialize`/tool-result payloads and `WWW-Authenticate` headers can be sizable.
- **Security Posture**: Review [SECURITY.md](../SECURITY.md) for overall hardening guidance.
