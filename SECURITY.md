# Security Policy

## Supported Versions

Security fixes are provided for the latest state of the `main` branch and the most recent `1.x` release and container tags.

| Version / Branch | Supported |
| :--- | :--- |
| `main` / latest `1.x` | Yes |
| Older snapshots / tags | No |

---

## Reporting a Vulnerability

**Please do not report security vulnerabilities through public GitHub issues, pull requests, or discussions.**

If you discover a security issue in STACKIT Resource Explorer, report it privately using either of the following channels:

- **GitHub Private Vulnerability Reporting**: [Open a security advisory](https://github.com/harald-landvoigt/stackit-resource-explorer/security/advisories/new)
- **Email**: [harald@landvoigt-it.com](mailto:harald@landvoigt-it.com)

Please include as much of the following information as possible so the report can be reproduced and resolved quickly:

- Description of the vulnerability and affected component (backend, frontend, Docker/Nginx, or CI/CD).
- Steps to reproduce, proof of concept, or relevant log/configuration snippets (redacting any secrets).
- Potential impact (e.g., credential exposure, SSRF, SQL injection, unauthorized access).

---

## Security Architecture & Deployment Notes

When deploying STACKIT Resource Explorer in your environment, keep the following design characteristics and operational safeguards in mind:

- **Opt-In OIDC User Authentication (Disabled by Default)**: Built-in OpenID Connect authentication (`ApplicationType.HYBRID` with PKCE `S256` and AES-GCM encrypted `HttpOnly` split cookies) is opt-in and **disabled by default** (`STACKIT_AUTH_ENABLED=false`).
  - For shared or internet-facing deployments, enable OIDC (`STACKIT_AUTH_ENABLED=true`), set `STACKIT_AUTH_COOKIE_SECURE=true` behind TLS, and provide a `>= 32`-character `STACKIT_AUTH_SESSION_SECRET` (see [Authentication Setup Guide](docs/authentication.md) and [ADR-0001](docs/adr/0001-oidc-bff-authentication.md)). Granular RBAC is not yet enforced—every authenticated user receives full read-only access.
  - If `STACKIT_AUTH_ENABLED=false`, **deploy only inside a trusted internal network, VPN, or behind an authenticating reverse proxy.** Do not expose an unauthenticated instance directly to the public internet.
- **Read-Only Resource API & BFF Auth Surface**: Resource endpoints expose only `GET` routes (`/resources`, `/resources/{id}`, `/resources/billing-summary`, `/resources/access-issues`); no resource mutation endpoints exist. The MCP endpoint `POST /mcp` (read-only JSON-RPC 2.0 tools/skills for AI agents, see [docs/mcp.md](docs/mcp.md) and [ADR-0002](docs/adr/0002-mcp-streamable-http-server.md)) is protected by the same `AuthRequestFilter` as `/resources/**`. When OIDC is enabled, unauthenticated requests to `/resources/**` and `/mcp` return `401 Unauthorized`, and the BFF exposes `GET /auth/me`, `GET /auth/login`, and `POST /auth/logout` (plus `GET /auth/callback` handled by Quarkus OIDC). Unauthenticated `/mcp` `401`s additionally carry a RFC 9728 `WWW-Authenticate: Bearer resource_metadata="..."` header pointing at the **unauthenticated** `GET /.well-known/oauth-protected-resource` / `GET /.well-known/oauth-protected-resource/mcp` discovery endpoints, which serve only static OAuth metadata (never resource data) and return `404` when `STACKIT_AUTH_ENABLED=false`.
- **Strictly Read-Only SKE (Kubernetes) Scraping**: `SkeApiClient` only calls read-only cluster metadata endpoints (`/v2/projects/{projectId}/regions/{region}/clusters`). It never invokes credential-minting or kubeconfig endpoints (`/credentials`, `/kubeconfig`, `/rotate-credentials`).
- **Ephemeral Just-In-Time (JIT) S3 Credentials**: To inspect bucket ACLs and policies, `S3JitKeyManager` mints temporary 15-minute S3 access keys in an isolated `resource-explorer-audit` credentials group and deletes both the key and credentials group in `finally` and error-cleanup blocks. If only read-only Object Storage roles (`objectstorage.viewer` / `objectstorage.auditor`) are granted, JIT minting fails safely and buckets degrade to `UNKNOWN` exposure status.
- **Credential & Secret Hygiene**:
  - Mount the STACKIT service account key (`scraper.json`) read-only (`:ro`) in containers.
  - Never commit service account keys, `.env` files, or credentials to git (`.keys/`, `scraper.json`, `*.key.json`, `.env`, and `**/.env` are excluded in `.gitignore`).
  - Change the default local PostgreSQL credentials (`resource-explorer` / `stackit`) in `docker/docker-compose.yml` before running outside local development.
- **Log & Error Sanitization**: `StackitConstants.cleanErrorMessage` (both `String` and `Throwable` overloads, including STACKIT SDK `ApiException` response bodies) strips multiline HTTP response header blocks, redacts bearer tokens, passwords, secrets, and access keys, and truncates upstream error strings to 500 characters before writing to application logs or storing entries in `AccessIssueRegistry`. For OIDC back-channel traffic, `OidcCommunicationLogger` strips query/fragment strings and logs only safe metadata (`method`, sanitized URL, `grant_type`, status, duration) without exposing client secrets, authorization codes, or raw JWTs.
