# Deployment, Configuration & Development Guide

Complete guide for running **STACKIT Resource Explorer** with Docker Compose, configuring environment variables, developing locally, and understanding the CI/CD pipeline. Return to the [project README](../README.md) for a high-level overview.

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

These variables can be set in a `.env` file (see [docker/.env.example](../docker/.env.example)) or passed directly on the command line:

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
| `stackit.ske.delay` | `STACKIT_SKE_DELAY` | `5m` | Startup delay before initial SKE scrape (all 11 scrapers support `stackit.<service>.delay`, staggered `0s`–`5m`; see [backend/README.md](../backend/README.md#configuration-properties--environment-variables)) |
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

### Opt-In OIDC Authentication Variables

All `STACKIT_AUTH_*` settings are optional when `STACKIT_AUTH_ENABLED=false` (default). See [Authentication Setup Guide](authentication.md) for the complete reference and provider examples (`keycloak`, `entra`, `cognito`, `generic`).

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

## Local Development & Testing

See [CONTRIBUTING.md](../CONTRIBUTING.md), [backend/README.md](../backend/README.md), and [frontend/README.md](../frontend/README.md) for full coding standards and setup details.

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
  - Builds and publishes `linux/amd64` container images (Backend via Quarkus Jib, Frontend via Docker Buildx) to GitHub Container Registry (`ghcr.io`) on pushes to `main`/`master`, `feat/**` (`edge` + `sha-<7>`), release tags `v*`, and `workflow_dispatch` (native `linux/arm64` multi-arch publishing is tracked in the [Roadmap](roadmap.md)).
  - Tags release git tags (`vX.Y.Z`) with full SemVer patch (`X.Y.Z`), floating minor (`X.Y`), floating major (`X`), `latest`, and `edge`.
  - Injects standard OCI metadata labels (`version`, `revision`, `source`, `description`).
