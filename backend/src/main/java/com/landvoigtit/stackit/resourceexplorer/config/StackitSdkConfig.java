package com.landvoigtit.stackit.resourceexplorer.config;

import cloud.stackit.sdk.core.KeyFlowAuthenticator;
import cloud.stackit.sdk.core.config.CoreConfiguration;
import cloud.stackit.sdk.iaas.v1api.api.IaasApi;
import cloud.stackit.sdk.alb.v2api.api.AlbApi;
import cloud.stackit.sdk.objectstorage.v2api.api.ObjectStorageApi;
import cloud.stackit.sdk.resourcemanager.v0api.api.ResourceManagerApi;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import com.landvoigtit.stackit.resourceexplorer.billing.BillingApiClient;
import com.landvoigtit.stackit.resourceexplorer.dns.DnsApiClient;
import com.landvoigtit.stackit.resourceexplorer.ske.SkeApiClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@ApplicationScoped
@Slf4j
public class StackitSdkConfig {

    @ConfigProperty(name = "stackit.sdk.service-account-key-path")
    Optional<String> serviceAccountKeyPath;

    @ConfigProperty(name = "stackit.billing.api-url", defaultValue = StackitConstants.DEFAULT_BILLING_API_URL)
    String billingApiUrl;

    @ConfigProperty(name = "stackit.authorization.api-url", defaultValue = StackitConstants.DEFAULT_AUTHORIZATION_API_URL)
    String authorizationApiUrl;

    @ConfigProperty(name = "stackit.service-account.api-url", defaultValue = StackitConstants.DEFAULT_SERVICE_ACCOUNT_API_URL)
    String serviceAccountApiUrl;

    @ConfigProperty(name = "stackit.dns.api-url", defaultValue = StackitConstants.DEFAULT_DNS_API_URL)
    String dnsApiUrl;

    @ConfigProperty(name = "stackit.ske.api-url", defaultValue = StackitConstants.DEFAULT_SKE_API_URL)
    String skeApiUrl;

    @ConfigProperty(name = "stackit.database.postgres-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_POSTGRES_FLEX_API_URL)
    String postgresFlexApiUrl;

    @ConfigProperty(name = "stackit.database.mongodb-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_MONGODB_FLEX_API_URL)
    String mongodbFlexApiUrl;

    @ConfigProperty(name = "stackit.database.opensearch-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_OPENSEARCH_API_URL)
    String opensearchApiUrl;

    @ConfigProperty(name = "stackit.database.mariadb-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_MARIADB_API_URL)
    String mariadbApiUrl;

    @ConfigProperty(name = "stackit.database.sqlserver-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_SQLSERVER_FLEX_API_URL)
    String sqlserverFlexApiUrl;

    @ConfigProperty(name = "stackit.database.valkey-url", defaultValue = com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_VALKEY_API_URL)
    String valkeyApiUrl;

    @ConfigProperty(name = "stackit.regions", defaultValue = "eu01,eu02")
    List<String> regions;

    @ConfigProperty(name = "stackit.discovery.cache-ttl", defaultValue = "10m")
    Duration discoveryCacheTtl;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile ResilientKeyFlowAuthenticator authenticator;
    private final ConcurrentHashMap<String, IaasApi> regionalIaasApis = new ConcurrentHashMap<>();

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DEFAULT_WRITE_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DEFAULT_CALL_TIMEOUT = Duration.ofSeconds(60);

    private final OkHttpClient sharedBaseClient = new OkHttpClient.Builder()
            .connectTimeout(DEFAULT_CONNECT_TIMEOUT)
            .readTimeout(DEFAULT_READ_TIMEOUT)
            .writeTimeout(DEFAULT_WRITE_TIMEOUT)
            .callTimeout(DEFAULT_CALL_TIMEOUT)
            .build();

    public record ParsedKeyfile(String email, String sub, String projectId, String keyAlgorithm) {}
    private volatile ParsedKeyfile cachedKeyfile;

    private ParsedKeyfile getOrLoadKeyfile() {
        if (cachedKeyfile != null) {
            return cachedKeyfile;
        }
        synchronized (this) {
            if (cachedKeyfile != null) {
                return cachedKeyfile;
            }
            if (serviceAccountKeyPath == null || serviceAccountKeyPath.isEmpty() || serviceAccountKeyPath.get().isBlank()) {
                cachedKeyfile = new ParsedKeyfile(null, null, null, null);
                return cachedKeyfile;
            }
            final Path path = Path.of(serviceAccountKeyPath.get());
            if (!Files.isRegularFile(path)) {
                cachedKeyfile = new ParsedKeyfile(null, null, null, null);
                return cachedKeyfile;
            }
            try {
                final String content = Files.readString(path);
                final JsonNode node = objectMapper.readTree(content);
                String email = null;
                if (node.has("credentials") && node.get("credentials").has("iss")) {
                    email = node.get("credentials").get("iss").asString("");
                } else if (node.has("email")) {
                    email = node.get("email").asString("");
                }
                String sub = null;
                if (node.has("credentials") && node.get("credentials").has("sub")) {
                    sub = node.get("credentials").get("sub").asString("");
                } else if (node.has("id")) {
                    sub = node.get("id").asString("");
                }
                String projectId = node.has("projectId") ? node.get("projectId").asString("") : null;
                String keyAlgorithm = node.has("keyAlgorithm") ? node.get("keyAlgorithm").asString("") : null;
                cachedKeyfile = new ParsedKeyfile(email, sub, projectId, keyAlgorithm);
            } catch (final Exception e) {
                log.warn("Could not parse service account keyfile: {}", e.getMessage());
                cachedKeyfile = new ParsedKeyfile(null, null, null, null);
            }
            return cachedKeyfile;
        }
    }

    public void onStartup(@Observes final StartupEvent event) {
        validateConfigurationOnStartup();
    }

    public void validateConfigurationOnStartup() {
        final String pathStr = serviceAccountKeyPath.orElse(null);
        log.info("Checking STACKIT service account key configuration. Configured path: '{}'", pathStr);
        if (pathStr == null || pathStr.isBlank()) {
            log.warn("STACKIT service account key path is NOT set. Cloud resource scrapers and live API discovery will be disabled.");
            return;
        }

        final Path path = Path.of(pathStr);
        if (!Files.exists(path)) {
            log.error("STACKIT service account key file does NOT exist at path '{}'! " +
                    "If running with Docker Compose, ensure the host keyfile exists and is mounted " +
                    "(check STACKIT_KEY_FILE environment variable or place scraper.json alongside docker-compose.yml).", pathStr);
            return;
        }

        if (Files.isDirectory(path)) {
            log.error("STACKIT service account key path '{}' is a DIRECTORY, not a file! " +
                    "This happens when Docker bind-mounts a host path that did not exist at container startup. " +
                    "Please remove the created directory on the host and provide a valid JSON key file.", pathStr);
            return;
        }

        if (!Files.isReadable(path)) {
            log.error("STACKIT service account key file at '{}' is NOT readable. Check file permissions.", pathStr);
            return;
        }

        try {
            final long fileSize = Files.size(path);
            if (fileSize == 0) {
                log.error("STACKIT service account key file at '{}' is EMPTY (0 bytes).", pathStr);
                return;
            }
            final String content = Files.readString(path);
            final JsonNode node = objectMapper.readTree(content);
            final String iss = (node.has("credentials") && node.get("credentials").has("iss"))
                    ? node.get("credentials").get("iss").asString("<unknown>")
                    : node.path("email").asString("<unknown>");
            final String projId = node.path("projectId").asString("<none>");
            log.info("STACKIT service account key file verified successfully at '{}' (size: {} bytes, subject: {}, projectId: {}).",
                    pathStr, fileSize, iss, projId);
        } catch (final Exception e) {
            log.error("Failed to parse STACKIT service account key JSON from '{}': {}", pathStr, e.getMessage(), e);
        }
    }

    public Optional<String> getServiceAccountKeyPath() {
        return serviceAccountKeyPath != null ? serviceAccountKeyPath : Optional.empty();
    }

    public String getBillingApiUrl() {
        return (billingApiUrl != null && !billingApiUrl.isBlank())
                ? billingApiUrl
                : StackitConstants.DEFAULT_BILLING_API_URL;
    }

    public String getAuthorizationApiUrl() {
        return (authorizationApiUrl != null && !authorizationApiUrl.isBlank())
                ? authorizationApiUrl
                : StackitConstants.DEFAULT_AUTHORIZATION_API_URL;
    }

    public String getServiceAccountApiUrl() {
        return (serviceAccountApiUrl != null && !serviceAccountApiUrl.isBlank())
                ? serviceAccountApiUrl
                : StackitConstants.DEFAULT_SERVICE_ACCOUNT_API_URL;
    }

    public String getDnsApiUrl() {
        return (dnsApiUrl != null && !dnsApiUrl.isBlank())
                ? dnsApiUrl
                : StackitConstants.DEFAULT_DNS_API_URL;
    }

    public String getSkeApiUrl() {
        return (skeApiUrl != null && !skeApiUrl.isBlank())
                ? skeApiUrl
                : StackitConstants.DEFAULT_SKE_API_URL;
    }

    public String getPostgresFlexApiUrl() {
        return (postgresFlexApiUrl != null && !postgresFlexApiUrl.isBlank())
                ? postgresFlexApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_POSTGRES_FLEX_API_URL;
    }

    public String getMongodbFlexApiUrl() {
        return (mongodbFlexApiUrl != null && !mongodbFlexApiUrl.isBlank())
                ? mongodbFlexApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_MONGODB_FLEX_API_URL;
    }

    public String getOpensearchApiUrl() {
        return (opensearchApiUrl != null && !opensearchApiUrl.isBlank())
                ? opensearchApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_OPENSEARCH_API_URL;
    }

    public String getMariadbApiUrl() {
        return (mariadbApiUrl != null && !mariadbApiUrl.isBlank())
                ? mariadbApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_MARIADB_API_URL;
    }

    public String getSqlserverFlexApiUrl() {
        return (sqlserverFlexApiUrl != null && !sqlserverFlexApiUrl.isBlank())
                ? sqlserverFlexApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_SQLSERVER_FLEX_API_URL;
    }

    public String getValkeyApiUrl() {
        return (valkeyApiUrl != null && !valkeyApiUrl.isBlank())
                ? valkeyApiUrl
                : com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient.DEFAULT_VALKEY_API_URL;
    }

    public List<String> getRegions() {
        if (regions == null || regions.isEmpty()) {
            return StackitConstants.DEFAULT_REGIONS;
        }
        final List<String> list = regions.stream()
                .map(String::trim)
                .map(String::toLowerCase)
                .filter(r -> !r.isBlank())
                .distinct()
                .toList();
        return list.isEmpty() ? StackitConstants.DEFAULT_REGIONS : list;
    }

    public Duration getDiscoveryCacheTtl() {
        return discoveryCacheTtl != null ? discoveryCacheTtl : Duration.ofMinutes(10);
    }

    public void registerRegionalIaasApi(final String region, final IaasApi api) {
        if (region != null && !region.isBlank() && api != null) {
            regionalIaasApis.put(region.trim().toLowerCase(), api);
        }
    }

    public IaasApi iaasApiForRegion(final String region) {
        return iaasApiForRegion(region, null);
    }

    public IaasApi iaasApiForRegion(final String region, final IaasApi defaultApi) {
        if (region == null || region.isBlank()) {
            if (defaultApi != null) {
                return defaultApi;
            }
            final CoreConfiguration config = coreConfiguration();
            return iaasApi(okHttpClient(config), config);
        }
        final String trimmed = region.trim().toLowerCase();
        if (regionalIaasApis.containsKey(trimmed)) {
            return regionalIaasApis.get(trimmed);
        }
        if (defaultApi != null && defaultApi.getClass().getName().contains("Mock")) {
            return defaultApi;
        }
        return regionalIaasApis.computeIfAbsent(trimmed, r -> {
            try {
                final CoreConfiguration config = coreConfiguration();
                final OkHttpClient client = okHttpClient(config);
                final IaasApi api = new IaasApi(client, config);
                api.setCustomBaseUrl("https://iaas.api." + r + ".stackit.cloud");
                return api;
            } catch (final IOException e) {
                throw new IllegalStateException("Failed to initialize regional IaasApi for region " + r, e);
            }
        });
    }

    public String getMembersUrl(final String projectId) {
        return StackitConstants.formatMembersUrl(getAuthorizationApiUrl(), projectId);
    }

    public String getServiceAccountsUrl(final String projectId) {
        return StackitConstants.formatServiceAccountsUrl(getServiceAccountApiUrl(), projectId);
    }

    public String getServiceAccountKeysUrl(final String projectId, final String serviceAccountId) {
        return StackitConstants.formatServiceAccountKeysUrl(getServiceAccountApiUrl(), projectId, serviceAccountId);
    }

    public String getServiceAccountTokensUrl(final String projectId, final String serviceAccountId) {
        return StackitConstants.formatServiceAccountTokensUrl(getServiceAccountApiUrl(), projectId, serviceAccountId);
    }

    public synchronized ResilientKeyFlowAuthenticator resilientKeyFlowAuthenticator(final CoreConfiguration config) {
        if (authenticator != null) {
            return authenticator;
        }
        if (config == null || config.getServiceAccountKeyPath() == null || config.getServiceAccountKeyPath().isBlank()) {
            return null;
        }
        final Path path = Path.of(config.getServiceAccountKeyPath());
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            return null;
        }
        try {
            final OkHttpClient baseClient = sharedBaseClient.newBuilder().build();
            authenticator = new ResilientKeyFlowAuthenticator(baseClient, config);
            return authenticator;
        } catch (final IOException e) {
            log.error("Failed to initialize ResilientKeyFlowAuthenticator with key at '{}': {}", config.getServiceAccountKeyPath(), e.getMessage(), e);
            throw new IllegalStateException("Failed to initialize ResilientKeyFlowAuthenticator", e);
        }
    }

    public synchronized ResilientKeyFlowAuthenticator getOrCreateAuthenticator() {
        if (authenticator == null) {
            if (serviceAccountKeyPath == null || serviceAccountKeyPath.isEmpty() || serviceAccountKeyPath.get().isBlank()) {
                log.warn("Cannot create authenticator: stackit.sdk.service-account-key-path is not configured.");
                return null;
            }
            final Path path = Path.of(serviceAccountKeyPath.get());
            if (!Files.exists(path) || !Files.isRegularFile(path)) {
                log.warn("Cannot create authenticator: service account key file does not exist or is not a regular file at '{}'.", serviceAccountKeyPath.get());
                return null;
            }
            final CoreConfiguration config = coreConfiguration();
            return resilientKeyFlowAuthenticator(config);
        }
        return authenticator;
    }

    public JsonNode getAccessTokenClaims() {
        try {
            final ResilientKeyFlowAuthenticator auth = getOrCreateAuthenticator();
            if (auth == null) {
                log.info("Cannot retrieve access token claims: authenticator is not initialized.");
                return null;
            }
            final String token = auth.getAccessToken();
            if (token == null || token.isBlank()) {
                log.warn("Authentication returned an empty or null access token.");
                return null;
            }
            final String[] parts = token.split("\\.");
            if (parts.length >= 2) {
                final byte[] decoded = Base64.getUrlDecoder().decode(parts[1]);
                return objectMapper.readTree(decoded);
            } else {
                log.warn("Access token received is not in valid JWT dot-separated format.");
            }
        } catch (final Exception e) {
            log.error("Failed to retrieve STACKIT access token or decode claims: {}", e.getMessage(), e);
        }
        return null;
    }

    public String getDiscoveredOrganizationId() {
        final JsonNode claims = getAccessTokenClaims();
        if (claims != null && claims.has("organizations") && claims.get("organizations").isArray()) {
            final JsonNode orgs = claims.get("organizations");
            if (!orgs.isEmpty()) {
                return orgs.get(0).asString("");
            }
        }
        return null;
    }

    public String getDiscoveredProjectId() {
        final JsonNode claims = getAccessTokenClaims();
        if (claims != null && claims.has("stackit/project/project.id")) {
            final String pid = claims.get("stackit/project/project.id").asString("");
            if (pid != null && !pid.isBlank()) {
                return pid;
            }
        }
        // Fallback: extract projectId from cached keyfile metadata
        final String pid = getOrLoadKeyfile().projectId();
        if (pid != null && !pid.isBlank()) {
            log.info("Discovered initial project ID {} directly from cached service account keyfile.", pid);
            return pid;
        }
        return null;
    }

    public String getServiceAccountEmail() {
        final JsonNode claims = getAccessTokenClaims();
        if (claims != null && claims.has("email") && !claims.get("email").asString("").isBlank()) {
            return claims.get("email").asString("");
        }
        return getOrLoadKeyfile().email();
    }

    public String getServiceAccountId() {
        final JsonNode claims = getAccessTokenClaims();
        if (claims != null && claims.has("sub") && !claims.get("sub").asString("").isBlank()) {
            return claims.get("sub").asString("");
        }
        return getOrLoadKeyfile().sub();
    }

    public String getServiceAccountKeyAlgorithm() {
        return getOrLoadKeyfile().keyAlgorithm();
    }

    @Produces
    @Singleton
    public CoreConfiguration coreConfiguration() {
        final CoreConfiguration config = new CoreConfiguration();
        serviceAccountKeyPath.ifPresent(config::serviceAccountKeyPath);
        return config;
    }

    @Produces
    @Singleton
    public OkHttpClient okHttpClient(final CoreConfiguration config) {
        final ResilientKeyFlowAuthenticator auth = resilientKeyFlowAuthenticator(config);
        if (auth != null) {
            return sharedBaseClient.newBuilder()
                    .authenticator(auth)
                    .build();
        }
        return sharedBaseClient;
    }

    @Produces
    @Singleton
    public IaasApi iaasApi(final OkHttpClient httpClient, final CoreConfiguration config) {
        try {
            return new IaasApi(httpClient, config);
        } catch (final IOException e) {
            throw new IllegalStateException("Failed to initialize IaasApi", e);
        }
    }

    @Produces
    @Singleton
    public cloud.stackit.sdk.iaas.v2api.api.IaasApi iaasV2Api(final OkHttpClient httpClient, final CoreConfiguration config) {
        try {
            return new cloud.stackit.sdk.iaas.v2api.api.IaasApi(httpClient, config);
        } catch (final IOException e) {
            throw new IllegalStateException("Failed to initialize Iaas v2 Api", e);
        }
    }

    @Produces
    @Singleton
    public AlbApi albApi(final OkHttpClient httpClient, final CoreConfiguration config) {
        try {
            return new AlbApi(httpClient, config);
        } catch (final IOException e) {
            throw new IllegalStateException("Failed to initialize AlbApi", e);
        }
    }

    @Produces
    @Singleton
    public ObjectStorageApi objectStorageApi(final OkHttpClient httpClient, final CoreConfiguration config) {
        try {
            return new ObjectStorageApi(httpClient, config);
        } catch (final IOException e) {
            throw new IllegalStateException("Failed to initialize ObjectStorageApi", e);
        }
    }

    @Produces
    @Singleton
    public ResourceManagerApi resourceManagerApi(final OkHttpClient httpClient, final CoreConfiguration config) {
        try {
            return new ResourceManagerApi(httpClient, config);
        } catch (final IOException e) {
            throw new IllegalStateException("Failed to initialize ResourceManagerApi", e);
        }
    }

    @Produces
    @Singleton
    public BillingApiClient billingApiClient(final OkHttpClient httpClient) {
        return new BillingApiClient(httpClient, getBillingApiUrl());
    }

    @Produces
    @Singleton
    public DnsApiClient dnsApiClient(final OkHttpClient httpClient, final CoreConfiguration config) {
        final ResilientKeyFlowAuthenticator auth = resilientKeyFlowAuthenticator(config);
        return new DnsApiClient(httpClient, auth, getDnsApiUrl());
    }

    @Produces
    @Singleton
    public SkeApiClient skeApiClient(final OkHttpClient httpClient, final CoreConfiguration config) {
        final ResilientKeyFlowAuthenticator auth = resilientKeyFlowAuthenticator(config);
        return new SkeApiClient(httpClient, auth, getSkeApiUrl());
    }

    @Produces
    @Singleton
    public com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient databaseApiClient(
            final OkHttpClient httpClient,
            final CoreConfiguration config) {
        final ResilientKeyFlowAuthenticator auth = resilientKeyFlowAuthenticator(config);
        final java.util.Map<String, String> customUrls = new java.util.HashMap<>();
        if (postgresFlexApiUrl != null && !postgresFlexApiUrl.isBlank()) {
            customUrls.put("postgresql", postgresFlexApiUrl);
        }
        if (mongodbFlexApiUrl != null && !mongodbFlexApiUrl.isBlank()) {
            customUrls.put("mongodb", mongodbFlexApiUrl);
        }
        if (opensearchApiUrl != null && !opensearchApiUrl.isBlank()) {
            customUrls.put("opensearch", opensearchApiUrl);
        }
        if (mariadbApiUrl != null && !mariadbApiUrl.isBlank()) {
            customUrls.put("mariadb", mariadbApiUrl);
        }
        if (sqlserverFlexApiUrl != null && !sqlserverFlexApiUrl.isBlank()) {
            customUrls.put("sqlserver", sqlserverFlexApiUrl);
        }
        if (valkeyApiUrl != null && !valkeyApiUrl.isBlank()) {
            customUrls.put("valkey", valkeyApiUrl);
        }
        return new com.landvoigtit.stackit.resourceexplorer.database.DatabaseApiClient(httpClient, auth, customUrls);
    }
}

