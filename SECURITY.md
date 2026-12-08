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

- **No Built-In User Authentication**: The Angular dashboard and REST API (`/resources/**`) currently run without authentication or RBAC. **Deploy only inside a trusted internal network, VPN, or behind an authenticating reverse proxy (such as OIDC / OAuth2 / SSO).** Do not expose the application directly to the public internet without external authentication.
- **Read-Only REST API**: The backend exposes only `GET` endpoints (`/resources`, `/resources/{id}`, `/resources/billing-summary`, `/resources/access-issues`). No mutation endpoints (`POST`, `PUT`, `DELETE`) are exposed; inventory data is ingested exclusively by internal scheduled scrapers.
- **Strictly Read-Only SKE (Kubernetes) Scraping**: `SkeApiClient` only calls read-only cluster metadata endpoints (`/v2/projects/{projectId}/regions/{region}/clusters`). It never invokes credential-minting or kubeconfig endpoints (`/credentials`, `/kubeconfig`, `/rotate-credentials`).
- **Ephemeral Just-In-Time (JIT) S3 Credentials**: To inspect bucket ACLs and policies, `S3JitKeyManager` mints temporary 15-minute S3 access keys in an isolated `resource-explorer-audit` credentials group and deletes both the key and credentials group in `finally` and error-cleanup blocks. If only read-only Object Storage roles (`objectstorage.viewer` / `objectstorage.auditor`) are granted, JIT minting fails safely and buckets degrade to `UNKNOWN` exposure status.
- **Credential & Secret Hygiene**:
  - Mount the STACKIT service account key (`scraper.json`) read-only (`:ro`) in containers.
  - Never commit service account keys or credentials to git (`.keys/`, `scraper.json`, and `*.key.json` are excluded in `.gitignore`).
  - Change the default local PostgreSQL credentials (`resource-explorer` / `stackit`) in `docker/docker-compose.yml` before running outside local development.
- **Log & Error Sanitization**: `StackitConstants.cleanErrorMessage` strips HTTP response header blocks, redacts bearer tokens, passwords, secrets, and access keys, and truncates upstream error strings to 500 characters before logging or storing entries in `AccessIssueRegistry`.
