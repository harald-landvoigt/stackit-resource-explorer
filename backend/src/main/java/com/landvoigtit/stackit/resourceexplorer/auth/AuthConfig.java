package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Configuration holder and startup validator for opt-in OIDC authentication settings.
 */
@ApplicationScoped
@Slf4j
public class AuthConfig {

    public static final int MIN_SESSION_SECRET_LENGTH = 32;
    public static final int DEFAULT_IDLE_TIMEOUT_SECONDS = 1800;

    private final boolean enabled;
    private final String provider;
    private final Optional<String> providerName;
    private final Optional<String> issuerUrl;
    private final Optional<String> clientId;
    private final Optional<String> clientSecret;
    private final String scopes;
    private final boolean pkceRequired;
    private final Optional<String> verifyAccessToken;
    private final Optional<String> endSessionUrl;
    private final Optional<String> postLogoutUriParam;
    private final Optional<String> sessionSecret;
    private final boolean cookieSecure;
    private final Optional<String> publicUrl;
    private final int idleTimeoutSeconds;

    private volatile String generatedSessionSecret;

    @Inject
    public AuthConfig(
            @ConfigProperty(name = "stackit.auth.enabled", defaultValue = "false") final boolean enabled,
            @ConfigProperty(name = "stackit.auth.provider", defaultValue = "generic") final String provider,
            @ConfigProperty(name = "stackit.auth.provider-name") final Optional<String> providerName,
            @ConfigProperty(name = "stackit.auth.issuer-url") final Optional<String> issuerUrl,
            @ConfigProperty(name = "stackit.auth.client-id") final Optional<String> clientId,
            @ConfigProperty(name = "stackit.auth.client-secret") final Optional<String> clientSecret,
            @ConfigProperty(name = "stackit.auth.scopes", defaultValue = "openid profile email") final String scopes,
            @ConfigProperty(name = "stackit.auth.pkce-required", defaultValue = "true") final boolean pkceRequired,
            @ConfigProperty(name = "stackit.auth.verify-access-token") final Optional<String> verifyAccessToken,
            @ConfigProperty(name = "stackit.auth.end-session-url") final Optional<String> endSessionUrl,
            @ConfigProperty(name = "stackit.auth.post-logout-uri-param") final Optional<String> postLogoutUriParam,
            @ConfigProperty(name = "stackit.auth.session-secret") final Optional<String> sessionSecret,
            @ConfigProperty(name = "stackit.auth.cookie-secure", defaultValue = "false") final boolean cookieSecure,
            @ConfigProperty(name = "stackit.auth.public-url") final Optional<String> publicUrl,
            @ConfigProperty(name = "stackit.auth.idle-timeout-seconds", defaultValue = "1800") final int idleTimeoutSeconds) {
        this.enabled = enabled;
        this.provider = provider;
        this.providerName = providerName != null ? providerName : Optional.empty();
        this.issuerUrl = issuerUrl != null ? issuerUrl : Optional.empty();
        this.clientId = clientId != null ? clientId : Optional.empty();
        this.clientSecret = clientSecret != null ? clientSecret : Optional.empty();
        this.scopes = scopes;
        this.pkceRequired = pkceRequired;
        this.verifyAccessToken = verifyAccessToken != null ? verifyAccessToken : Optional.empty();
        this.endSessionUrl = endSessionUrl != null ? endSessionUrl : Optional.empty();
        this.postLogoutUriParam = postLogoutUriParam != null ? postLogoutUriParam : Optional.empty();
        this.sessionSecret = sessionSecret != null ? sessionSecret : Optional.empty();
        this.cookieSecure = cookieSecure;
        this.publicUrl = publicUrl != null ? publicUrl : Optional.empty();
        this.idleTimeoutSeconds = Math.max(0, idleTimeoutSeconds);
    }

    AuthConfig(
            final boolean enabled,
            final String provider,
            final Optional<String> providerName,
            final Optional<String> issuerUrl,
            final Optional<String> clientId,
            final Optional<String> clientSecret,
            final String scopes,
            final boolean pkceRequired,
            final Optional<String> verifyAccessToken,
            final Optional<String> endSessionUrl,
            final Optional<String> postLogoutUriParam,
            final Optional<String> sessionSecret,
            final boolean cookieSecure,
            final Optional<String> publicUrl) {
        this(enabled, provider, providerName, issuerUrl, clientId, clientSecret, scopes, pkceRequired,
                verifyAccessToken, endSessionUrl, postLogoutUriParam, sessionSecret, cookieSecure, publicUrl,
                DEFAULT_IDLE_TIMEOUT_SECONDS);
    }

    public void onStartup(@Observes final StartupEvent event) {
        validateOnStartup();
    }

    /**
     * Validates OIDC configuration when enabled and logs startup posture without leaking secrets.
     */
    public void validateOnStartup() {
        if (!enabled) {
            log.info("OIDC authentication is disabled (stackit.auth.enabled=false); running in unauthenticated mode.");
            return;
        }
        final String resolvedIssuer = getIssuerUrl().orElse(null);
        final String resolvedClientId = getClientId().orElse(null);
        if (resolvedIssuer == null) {
            throw new IllegalStateException("stackit.auth.issuer-url (STACKIT_AUTH_ISSUER_URL) must be set when stackit.auth.enabled=true");
        }
        if (resolvedClientId == null) {
            throw new IllegalStateException("stackit.auth.client-id (STACKIT_AUTH_CLIENT_ID) must be set when stackit.auth.enabled=true");
        }
        if (!hasValidConfiguredSessionSecret()) {
            log.warn("STACKIT_AUTH_SESSION_SECRET is missing or shorter than {} characters; using an ephemeral random secret. "
                    + "Sessions will be invalidated on restart or across replicas.", MIN_SESSION_SECRET_LENGTH);
        }
        log.info("OIDC authentication enabled: provider={} ('{}'), issuer='{}', pkceRequired={}, verifyAccessToken={}, cookieSecure={}",
                getProviderType(), getEffectiveProviderName(), resolvedIssuer,
                pkceRequired, isEffectiveVerifyAccessToken(), cookieSecure);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public AuthProviderType getProviderType() {
        return AuthProviderType.fromString(provider);
    }

    public String getEffectiveProviderName() {
        return nonBlank(providerName).orElseGet(() -> getProviderType().defaultDisplayName());
    }

    public Optional<String> getIssuerUrl() {
        return nonBlank(issuerUrl).map(u -> u.replaceAll("/+$", ""));
    }

    public Optional<String> getClientId() {
        return nonBlank(clientId);
    }

    public Optional<String> getClientSecret() {
        return nonBlank(clientSecret);
    }

    public boolean isPkceRequired() {
        return pkceRequired;
    }

    public boolean isEffectiveVerifyAccessToken() {
        final Optional<String> configured = nonBlank(verifyAccessToken);
        if (configured.isEmpty()) {
            return getProviderType().defaultVerifyAccessToken();
        }
        final String raw = configured.get();
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        log.warn("Invalid stackit.auth.verify-access-token value '{}'; falling back to provider preset default.", raw);
        return getProviderType().defaultVerifyAccessToken();
    }

    public Optional<String> getEndSessionUrl() {
        return nonBlank(endSessionUrl);
    }

    public String getEffectivePostLogoutUriParam() {
        return nonBlank(postLogoutUriParam).orElseGet(() -> getProviderType().defaultPostLogoutUriParam());
    }

    public boolean isCookieSecure() {
        return cookieSecure;
    }

    public Optional<String> getPublicUrl() {
        return nonBlank(publicUrl).map(u -> u.replaceAll("/+$", ""));
    }

    public int getIdleTimeoutSeconds() {
        return idleTimeoutSeconds;
    }

    /**
     * Parses configured scopes (whitespace or comma separated), always including {@code openid}.
     *
     * @return immutable list of OIDC scopes
     */
    public List<String> getParsedScopes() {
        final Set<String> parsed = new LinkedHashSet<>();
        parsed.add("openid");
        if (scopes != null && !scopes.isBlank()) {
            for (final String token : scopes.split("[\\s,]+")) {
                final String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    parsed.add(trimmed);
                }
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(parsed));
    }

    /**
     * Returns the configured session secret (when >= 32 chars) or a cached cryptographically random fallback.
     *
     * @return encryption secret suitable for Quarkus OIDC AES-GCM session state encryption
     */
    public String getEffectiveSessionSecret() {
        final Optional<String> configured = nonBlank(sessionSecret);
        if (configured.isPresent() && configured.get().length() >= MIN_SESSION_SECRET_LENGTH) {
            return configured.get();
        }
        String secret = generatedSessionSecret;
        if (secret == null) {
            synchronized (this) {
                secret = generatedSessionSecret;
                if (secret == null) {
                    final byte[] bytes = new byte[32];
                    new SecureRandom().nextBytes(bytes);
                    secret = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
                    generatedSessionSecret = secret;
                }
            }
        }
        return secret;
    }

    private boolean hasValidConfiguredSessionSecret() {
        final Optional<String> configured = nonBlank(sessionSecret);
        return configured.isPresent() && configured.get().length() >= MIN_SESSION_SECRET_LENGTH;
    }

    private static Optional<String> nonBlank(final Optional<String> value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = value.get().trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }
}
