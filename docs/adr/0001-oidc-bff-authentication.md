# ADR-0001: OIDC Authentication via Quarkus BFF (Hybrid Mode)

- **Status:** Accepted
- **Date:** 2026-12-08
- **Scope:** Authentication-only (RBAC and role-based tab/endpoint authorization deferred)
- **Configuration Model:** Single OIDC Identity Provider configured via environment variables

---

## Context & Problem Statement

STACKIT Resource Explorer currently runs without user authentication: the Angular 21 dashboard and Quarkus REST API (`/resources/**`) are open to anyone with network access (as documented in [SECURITY.md](../../SECURITY.md)). To support secure deployments across enterprise teams and cloud environments, the application needs pluggable OpenID Connect (OIDC) authentication that satisfies the following constraints:

1. **Multi-Vendor OIDC Compatibility**: Support standard OIDC providers via configuration without code changes—specifically **Keycloak**, **Microsoft Entra ID**, **Amazon Cognito User Pools** (including bridging **AWS IAM Identity Center** users via SAML 2.0 federation into Cognito), and any **generic OIDC 1.0** provider (Okta, Authentik, Dex, Auth0, etc.).
2. **Backwards-Compatible Opt-In Activation**: Authentication must be disabled by default (`STACKIT_AUTH_ENABLED=false`) so local development, existing Docker Compose workflows, and existing `@QuarkusTest` suites continue to work without requiring a running IdP.
3. **Strict Content Security Policy & Proxy Compatibility**: [docker/nginx.conf](../../docker/nginx.conf) enforces `connect-src 'self' http: ws:`. Performing OIDC token exchanges server-side avoids relaxing browser CSP headers or requiring per-IdP CORS configuration.
4. **Frontend Build Budgets**: [frontend/angular.json](../../frontend/angular.json) enforces a `32kB` `anyComponentStyle` warning budget (`app.scss` is already close to this threshold). Adding heavy client-side OIDC SDKs or large login styles into `App` risks exceeding build budgets.
5. **Deep-Link Preservation**: Shareable filter URLs (`/?q=...&type=...&tab=...`) must survive the login redirect round-trip.
6. **Optional Programmatic API Access**: Automated callers and CLI tools should be able to authenticate directly with `Authorization: Bearer <JWT>` alongside browser sessions.

---

## Decision

We will implement authentication using **Quarkus OIDC (`io.quarkus:quarkus-oidc`) as a Backend-for-Frontend (BFF) in `ApplicationType.HYBRID` mode**, paired with a lightweight Angular login gate, functional HTTP interceptor, and Nginx reverse-proxy wiring.

### 1. Quarkus BFF (`ApplicationType.HYBRID`) & Conditional Activation

- **Confidential BFF Flow**: Browser users authenticate via the OAuth 2.0 Authorization Code Flow with **PKCE (`S256`)** enabled by default (`pkceRequired=true`). Tokens are never exposed to JavaScript or `localStorage`/`sessionStorage`; Quarkus stores tokens in AES-GCM encrypted, `HttpOnly`, `SameSite=Lax` session cookies (`q_session`) with `split-tokens=true` so large IdP payloads never exceed browser 4KB cookie limits.
- **Hybrid API Access**: Setting `ApplicationType.HYBRID` allows non-browser API clients carrying `Authorization: Bearer <JWT>` to authenticate against `/resources/**` using the same IdP configuration.
- **Zero-Impact Disabled Mode**: Static OIDC discovery is disabled (`quarkus.oidc.tenant-enabled=false`). A `TenantConfigResolver` (`OidcProviderTenantResolver`) builds the `OidcTenantConfig` dynamically only when `stackit.auth.enabled=true`, and returns `null` when disabled—ensuring zero outbound IdP discovery calls at startup when authentication is off.

### 2. Single-IdP Environment Configuration & Provider Presets

Each deployment configures **one active OIDC provider** using flat `STACKIT_AUTH_*` environment variables, with provider presets (`generic`, `keycloak`, `entra`, `cognito`) encapsulating provider-specific protocol differences:

| Property (`application.properties`) | Environment Variable | Default | Purpose |
| :--- | :--- | :--- | :--- |
| `stackit.auth.enabled` | `STACKIT_AUTH_ENABLED` | `false` | Master opt-in authentication toggle |
| `stackit.auth.provider` | `STACKIT_AUTH_PROVIDER` | `generic` | Provider preset: `generic`, `keycloak`, `entra`, or `cognito` |
| `stackit.auth.provider-name` | `STACKIT_AUTH_PROVIDER_NAME` | *(preset default)* | Display label on the Sign In button |
| `stackit.auth.issuer-url` | `STACKIT_AUTH_ISSUER_URL` | *(required when enabled)* | OIDC issuer base URL for `/.well-known/openid-configuration` |
| `stackit.auth.client-id` | `STACKIT_AUTH_CLIENT_ID` | *(required when enabled)* | Registered OIDC Client ID |
| `stackit.auth.client-secret` | `STACKIT_AUTH_CLIENT_SECRET` | *(empty)* | OIDC Client Secret (optional for public PKCE clients) |
| `stackit.auth.scopes` | `STACKIT_AUTH_SCOPES` | `openid profile email` | Space-separated OIDC scopes |
| `stackit.auth.pkce-required` | `STACKIT_AUTH_PKCE_REQUIRED` | `true` | Enforce PKCE (`S256`) on Authorization Code Flow |
| `stackit.auth.verify-access-token` | `STACKIT_AUTH_VERIFY_ACCESS_TOKEN` | *(preset default)* | Override access-token JWT signature verification in cookie flow |
| `stackit.auth.end-session-url` | `STACKIT_AUTH_END_SESSION_URL` | *(discovered)* | Explicit RP-initiated logout URL (used by Cognito Hosted UI) |
| `stackit.auth.post-logout-uri-param` | `STACKIT_AUTH_POST_LOGOUT_URI_PARAM` | *(preset default)* | Query parameter for post-logout redirect (`logout_uri` for Cognito) |
| `stackit.auth.session-secret` | `STACKIT_AUTH_SESSION_SECRET` | *(ephemeral + WARN)* | >= 32-character secret for AES-GCM session cookie encryption |
| `stackit.auth.cookie-secure` | `STACKIT_AUTH_COOKIE_SECURE` | `false` | Force `Secure` cookie flag (set `true` behind HTTPS) |
| `stackit.auth.public-url` | `STACKIT_AUTH_PUBLIC_URL` | *(from proxy headers)* | Optional external base URL for callback and logout redirects |
| `stackit.auth.idle-timeout-seconds` | `STACKIT_AUTH_IDLE_TIMEOUT_SECONDS` | `1800` | Frontend inactivity auto-logout timeout in seconds (`0` disables) |

#### Provider Presets

| Preset | Default Display Label | `verify-access-token` Default | Logout Behavior | Claim Precedence (`displayName`) |
| :--- | :--- | :--- | :--- | :--- |
| `keycloak` | `Keycloak` | `true` | Discovered `end_session_endpoint` + `post_logout_redirect_uri` + `id_token_hint` | `name` → `preferred_username` → `email` → `sub` |
| `entra` | `Microsoft Entra ID` | `false` | Discovered `end_session_endpoint` + `post_logout_redirect_uri` | `name` → `preferred_username` → `upn` → `email` → `sub` |
| `cognito` | `AWS Cognito` | `true` | `STACKIT_AUTH_END_SESSION_URL` (if set) + `logout_uri` + `client_id`, or local `/` | `name` → `email` → `cognito:username` → `sub` |
| `generic` | `Single Sign-On` | `true` | Discovered `end_session_endpoint` + `post_logout_redirect_uri` | `name` → `preferred_username` → `email` → `sub` |

### 3. BFF HTTP Endpoint Contract

- **`GET /auth/me`**: Public endpoint (always returns HTTP `200`, never triggers redirects). Returns `{ authEnabled, authenticated, providerName, user: { subject, displayName, email }, idleTimeoutSeconds }`.
- **`GET /auth/login?returnTo=...`**: Top-level browser route initiating the OIDC `302` redirect. Quarkus OIDC preserves the original `/auth/login?returnTo=...` request across the IdP redirect via `restorePathAfterRedirect(true)`, and upon completion `ReturnToValidator` enforces that `returnTo` is a safe same-origin relative path (starts with a single `/`, not `//`, no `\`, no URI scheme, no CR/LF control characters, bounded length) before redirecting (`303`) so deep-link query parameters survive unchanged.
- **`GET /auth/callback`**: Quarkus OIDC authorization code callback endpoint.
- **`POST /auth/logout`**: Invalidates the server/cookie `OidcSession`, clears session cookies, and returns HTTP `200 { "logoutUrl": "..." }` so the frontend performs a top-level browser redirect cleanly.
- **`/resources/**`**: When `STACKIT_AUTH_ENABLED=true` and unauthenticated, always returns **JSON `401 Unauthorized`** (`java-script-auto-redirect=false`, never `302`), preventing XHR/Fetch CORS redirect failures.

### 4. Nginx Reverse Proxy & Angular SPA Integration

- **Nginx ([docker/nginx.conf](../../docker/nginx.conf))**: Add `location /auth` proxying to `http://backend:8080` with `Host`, `X-Real-IP`, `X-Forwarded-For`, `X-Forwarded-Proto`, and `X-Forwarded-Host` headers, plus `proxy_buffer_size 16k;` and `proxy_buffers 4 32k;` on `/auth` and `/resources` to accommodate large IdP session cookies without `502 Bad Gateway` errors. Enable Quarkus forwarded-header support (`quarkus.http.proxy.proxy-address-forwarding=true`, `enable-forwarded-host=true`).
- **Angular Frontend**:
  - `AuthService` (Signals-based) checks `GET /auth/me` before `App` issues `/resources`, `/resources/billing-summary`, or `/resources/access-issues` requests, and runs a configurable client-side inactivity auto-logout timer driven by `idleTimeoutSeconds` (`STACKIT_AUTH_IDLE_TIMEOUT_SECONDS`).
  - A standalone `LoginComponent` (with its own isolated SCSS file) renders the Sign In screen when `authEnabled && !authenticated`, keeping `app.scss` within the `32kB` component style budget.
  - A functional `authInterceptor` attaches `X-Requested-With: XMLHttpRequest` and handles `401`/`499` responses by resetting session state and displaying the login prompt with a session-expired notice while preserving the current deep-link URL.

---

## Identity Provider Design Notes

- **Keycloak**: Standard OIDC discovery (`https://<host>/realms/<realm>`) with PKCE and `end_session_endpoint`. A local `docker-compose.keycloak.yml` overlay can be used for end-to-end development and testing.
- **Microsoft Entra ID**: Standard OIDC v2.0 discovery (`https://login.microsoftonline.com/<tenant-id>/v2.0`). Microsoft Graph-scoped default access tokens are signed for Graph rather than custom API audiences and fail standard third-party JWT validation; therefore the `entra` preset defaults `verify-access-token=false` (relying on verified ID tokens for BFF sessions unless overridden when using a custom `api://` scope).
- **AWS IAM Identity Center & Amazon Cognito**: AWS IAM Identity Center does not expose a generic public OIDC discovery document (`/.well-known/openid-configuration`) with client credentials for third-party web application sign-in (its customer-managed OAuth apps serve Trusted Identity Propagation, while custom web SSO uses SAML 2.0). Therefore, AWS IAM Identity Center deployments use **Amazon Cognito User Pools** (federated to IAM Identity Center via SAML 2.0, or used directly) as a standard OIDC provider (`https://cognito-idp.<region>.amazonaws.com/<user-pool-id>`). The `cognito` preset handles Cognito's non-standard Hosted UI logout by wiring `STACKIT_AUTH_END_SESSION_URL` with `logout_uri` and `client_id`.
- **STACKIT Ecosystem**: STACKIT's own Identity Provider acts as a relying party for STACKIT Cloud Portal access rather than a Cognito-style customer user-pool OIDC server. Teams running STACKIT Resource Explorer on STACKIT integrate their corporate OIDC IdP (e.g., Entra ID, Okta) or self-hosted Keycloak on STACKIT.

---

## Alternatives Considered

1. **Browser-Only SPA OIDC PKCE (`angular-oauth2-oidc` / `msal-browser`)**
   - *Rejected*: Requires storing tokens in browser memory/`sessionStorage` or managing silent refresh iframes, requires loosening CSP `connect-src` and configuring CORS on every customer IdP, adds bundle weight to the Angular app, and leaves Cognito/Entra quirks to client JavaScript.
2. **External Auth Proxy Only (`oauth2-proxy`)**
   - *Rejected*: Forces operators to deploy and maintain an extra sidecar/container alongside Nginx and Quarkus, lacks native integration with Quarkus `SecurityIdentity` / `/auth/me` user context, and does not provide unified `hybrid` Bearer JWT validation on backend APIs.
3. **Native SAML 2.0 Service Provider inside Quarkus**
   - *Rejected*: Adds heavy XML signature/assertion dependencies, certificate management, and SAML metadata plumbing only needed for legacy/IAM Identity Center direct apps, whereas Cognito User Pools or Keycloak provide a clean, standard OIDC bridge.
4. **Simultaneous Multi-IdP Login Picker & Granular RBAC in Phase 1**
   - *Deferred*: Single-IdP configuration covers the vast majority of deployments with minimal operational complexity, and keeping authentication-only in Phase 1 avoids coupling app roles to provider-specific group claim formats prematurely. Because implementation uses `TenantConfigResolver` and a dedicated `auth/` package, both multi-IdP selection and role mapping can be layered on later without breaking changes.

---

## Consequences & Security Mitigations

### Positive
- Zero secrets or OIDC tokens ever reach browser JavaScript or web storage.
- Single codebase supports Keycloak, Microsoft Entra ID, Amazon Cognito (and AWS IAM Identity Center via Cognito SAML federation), and any compliant OIDC 1.0 provider via environment variables.
- Disabled by default (`STACKIT_AUTH_ENABLED=false`), preserving full compatibility for existing local setups and tests.
- Shares Quarkus's `hybrid` security pipeline, enabling future RBAC or Bearer-token CLI automation cleanly.

### Trade-Offs & Mitigations
- **Session Key Persistence**: Without `STACKIT_AUTH_SESSION_SECRET`, Quarkus generates a random encryption key at startup, invalidating browser cookies across restarts or multiple backend replicas. *Mitigation*: Log a clear startup `WARN` when omitted and document requiring a >= 32-character secret in production.
- **HTTPS Cookies**: `STACKIT_AUTH_COOKIE_SECURE` defaults to `false` so local HTTP testing on `localhost:8081` works seamlessly. *Mitigation*: Document setting `STACKIT_AUTH_COOKIE_SECURE=true` behind HTTPS reverse proxies/Ingress.
- **Large IdP Cookies**: Entra ID and Keycloak tokens can exceed Nginx's default 4KB/8KB header buffers. *Mitigation*: Configure `split-tokens=true` in Quarkus and `proxy_buffer_size 16k` / `proxy_buffers 4 32k` in [docker/nginx.conf](../../docker/nginx.conf).
- **Open Redirect Risk on `returnTo`**: *Mitigation*: Strictly validate `returnTo` in `ReturnToValidator` before storing or redirecting.
- **Code Quality & Style Budgets**: *Mitigation*: Enforce Cognitive Complexity `< 15` (`java:S3776`) and `final` modifiers in the new `auth/` package, and isolate login UI styles in a standalone `LoginComponent` to keep `app.scss` below `32kB`.

---

## References

- [SECURITY.md](../../SECURITY.md) — Current security posture and deployment recommendations
- [docker/nginx.conf](../../docker/nginx.conf) — Reverse proxy headers and Content Security Policy
- [backend/pom.xml](../../backend/pom.xml) — Quarkus `3.40.2` BOM and backend dependencies
- [frontend/angular.json](../../frontend/angular.json) — Angular build and `anyComponentStyle` (`32kB`) budgets
