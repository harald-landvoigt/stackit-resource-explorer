package com.landvoigtit.stackit.resourceexplorer.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Performs a non-fatal OIDC discovery reachability check at application startup when
 * authentication is enabled, logging {@code INFO} on success and {@code WARN} on failure
 * or configuration mismatch without failing startup.
 */
@ApplicationScoped
@Slf4j
public class OidcStartupReachabilityCheck {

    static final String WELL_KNOWN_PATH = "/.well-known/openid-configuration";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final AuthConfig authConfig;
    private final ObjectMapper objectMapper;
    private final OkHttpClient httpClient;

    @Inject
    public OidcStartupReachabilityCheck(final AuthConfig authConfig, final ObjectMapper objectMapper) {
        this(authConfig, objectMapper, new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT)
                .readTimeout(TIMEOUT)
                .callTimeout(TIMEOUT)
                .build());
    }

    OidcStartupReachabilityCheck(final AuthConfig authConfig,
                                 final ObjectMapper objectMapper,
                                 final OkHttpClient httpClient) {
        this.authConfig = authConfig;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    public void onStartup(@Observes final StartupEvent event) {
        checkReachability();
    }

    /**
     * Probes the configured OIDC discovery endpoint and logs the result.
     *
     * @return {@code true} if discovery returned HTTP 200 with all required endpoints and matching issuer
     */
    public boolean checkReachability() {
        if (authConfig == null || !authConfig.isEnabled()) {
            return false;
        }
        final String configuredIssuer = authConfig.getIssuerUrl().orElse(null);
        if (configuredIssuer == null) {
            return false;
        }
        final String discoveryUrl = configuredIssuer + WELL_KNOWN_PATH;
        final long startNanos = System.nanoTime();

        final Request request = new Request.Builder()
                .url(discoveryUrl)
                .get()
                .header("Accept", "application/json")
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            final long durationMs = elapsedMs(startNanos);
            if (!response.isSuccessful()) {
                log.warn("OIDC startup reachability check failed: url={} status={} durationMs={}",
                        discoveryUrl, response.code(), durationMs);
                return false;
            }
            final ResponseBody body = response.body();
            final String rawBody = body != null ? body.string() : "";
            final JsonNode doc = objectMapper.readTree(rawBody);

            final String discoveredIssuer = textOrNull(doc, "issuer");
            final String authEndpoint = textOrNull(doc, "authorization_endpoint");
            final String tokenEndpoint = textOrNull(doc, "token_endpoint");
            final String jwksUri = textOrNull(doc, "jwks_uri");

            final List<String> missing = new ArrayList<>();
            if (authEndpoint == null) {
                missing.add("authorization_endpoint");
            }
            if (tokenEndpoint == null) {
                missing.add("token_endpoint");
            }
            if (jwksUri == null) {
                missing.add("jwks_uri");
            }
            if (!missing.isEmpty()) {
                log.warn("OIDC startup reachability check returned incomplete discovery metadata: url={} missing={} durationMs={}",
                        discoveryUrl, missing, durationMs);
                return false;
            }

            if (discoveredIssuer != null
                    && !normalizeUrl(discoveredIssuer).equals(normalizeUrl(configuredIssuer))) {
                log.warn("OIDC startup reachability check detected issuer mismatch: configured='{}' discovered='{}' url={} durationMs={}",
                        configuredIssuer, discoveredIssuer, discoveryUrl, durationMs);
                return false;
            }

            log.info("OIDC startup reachability check succeeded: url={} issuer={} jwksUri={} durationMs={}",
                    discoveryUrl, discoveredIssuer != null ? discoveredIssuer : configuredIssuer, jwksUri, durationMs);
            return true;
        } catch (final IOException | RuntimeException e) {
            final long durationMs = elapsedMs(startNanos);
            log.warn("OIDC startup reachability check failed: url={} error='{}' durationMs={}",
                    discoveryUrl, e.getClass().getSimpleName() + ": " + e.getMessage(), durationMs);
            return false;
        }
    }

    private static String textOrNull(final JsonNode node, final String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        final String text = node.get(field).asText("").trim();
        return text.isEmpty() ? null : text;
    }

    private static String normalizeUrl(final String url) {
        return url.replaceAll("/+$", "");
    }

    private static long elapsedMs(final long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0L, System.nanoTime() - startNanos));
    }
}
