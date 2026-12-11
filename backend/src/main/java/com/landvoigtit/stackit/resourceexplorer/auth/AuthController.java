package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.IdToken;
import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcSession;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.net.URI;
import java.util.List;

/**
 * Backend-for-Frontend (BFF) authentication endpoints for session discovery, OIDC login initiation,
 * and RP-initiated logout.
 */
@Path("/auth")
@Produces(MediaType.APPLICATION_JSON)
@Slf4j
public class AuthController {

    private static final String CONFIG_METADATA_ATTRIBUTE = "configuration-metadata";

    private final AuthConfig authConfig;
    private final SecurityIdentity securityIdentity;
    private final Instance<OidcSession> oidcSessionInstance;
    private final Instance<OidcConfigurationMetadata> metadataInstance;
    private final Instance<JsonWebToken> accessTokenInstance;

    @Inject
    @IdToken
    Instance<JsonWebToken> idTokenInstance;

    @Inject
    public AuthController(
            final AuthConfig authConfig,
            final SecurityIdentity securityIdentity,
            final Instance<OidcSession> oidcSessionInstance,
            final Instance<OidcConfigurationMetadata> metadataInstance,
            final Instance<JsonWebToken> accessTokenInstance) {
        this(authConfig, securityIdentity, oidcSessionInstance, metadataInstance, null, accessTokenInstance);
    }

    AuthController(
            final AuthConfig authConfig,
            final SecurityIdentity securityIdentity,
            final Instance<OidcSession> oidcSessionInstance,
            final Instance<OidcConfigurationMetadata> metadataInstance,
            final Instance<JsonWebToken> idTokenInstance,
            final Instance<JsonWebToken> accessTokenInstance) {
        this.authConfig = authConfig;
        this.securityIdentity = securityIdentity;
        this.oidcSessionInstance = oidcSessionInstance;
        this.metadataInstance = metadataInstance;
        this.idTokenInstance = idTokenInstance;
        this.accessTokenInstance = accessTokenInstance;
    }

    /**
     * Reports whether authentication is enabled and returns the currently signed-in user profile if any.
     *
     * @return current authentication status payload
     */
    @GET
    @Path("/me")
    public AuthStatusDto me() {
        if (authConfig == null || !authConfig.isEnabled()) {
            return new AuthStatusDto(false, false, null, null, null);
        }
        final String providerName = authConfig.getEffectiveProviderName();
        final Integer idleTimeoutSeconds = authConfig.getIdleTimeoutSeconds() > 0
                ? authConfig.getIdleTimeoutSeconds()
                : null;
        if (isAnonymous()) {
            return new AuthStatusDto(true, false, providerName, null, idleTimeoutSeconds);
        }
        return new AuthStatusDto(true, true, providerName, extractUserProfile(), idleTimeoutSeconds);
    }

    /**
     * Completes OIDC top-level login flow and redirects back to the sanitized {@code returnTo} path.
     * Unauthenticated visitors are challenged at the HTTP security layer before reaching this method.
     *
     * @param returnTo optional post-login relative path and query string
     * @return redirect response to the sanitized relative path
     */
    @GET
    @Path("/login")
    public Response login(@QueryParam("returnTo") final String returnTo) {
        final String safeTarget = ReturnToValidator.sanitize(returnTo);
        return Response.seeOther(URI.create(safeTarget)).build();
    }

    /**
     * Clears the active BFF session cookie and returns the IdP RP-initiated logout URL (or {@code "/"}).
     *
     * @param uriInfo current request URI info
     * @param headers current request headers
     * @return logout target URL
     */
    @POST
    @Path("/logout")
    public LogoutResponseDto logout(@Context final UriInfo uriInfo, @Context final HttpHeaders headers) {
        if (authConfig == null || !authConfig.isEnabled()) {
            return new LogoutResponseDto("/");
        }
        final String rawIdToken = resolveRawIdToken();
        final String endSessionEndpoint = resolveEndSessionEndpoint();
        final String principal = !isAnonymous() && securityIdentity.getPrincipal() != null
                ? securityIdentity.getPrincipal().getName()
                : "anonymous";
        performLocalLogout();
        final String logoutUrl = buildLogoutUrl(endSessionEndpoint, rawIdToken, uriInfo, headers);
        log.info("OIDC logout initiated: principal={} idpEndSession={}",
                principal, OidcCommunicationLogger.stripQueryAndFragment(endSessionEndpoint));
        return new LogoutResponseDto(logoutUrl);
    }

    private boolean isAnonymous() {
        return securityIdentity == null || securityIdentity.isAnonymous();
    }

    private AuthUserDto extractUserProfile() {
        final JsonWebToken idToken = resolveToken(idTokenInstance);
        final JsonWebToken accessToken = resolveToken(accessTokenInstance);
        final String principalName = securityIdentity.getPrincipal() != null
                ? securityIdentity.getPrincipal().getName()
                : null;

        final String subject = firstNonBlank(
                claimAsString(idToken, "sub"),
                claimAsString(accessToken, "sub"),
                principalName);
        final String email = firstNonBlank(
                claimAsString(idToken, "email"),
                claimAsString(accessToken, "email"),
                claimAsString(idToken, "upn"),
                claimAsString(accessToken, "upn"));
        final String displayName = firstNonBlank(
                resolveClaimInOrder(idToken, accessToken, authConfig.getProviderType().displayNameClaimOrder()),
                principalName,
                subject);

        return new AuthUserDto(subject, displayName, email);
    }

    private String resolveRawIdToken() {
        final JsonWebToken idToken = resolveToken(idTokenInstance);
        if (idToken != null && idToken.getRawToken() != null && !idToken.getRawToken().isBlank()) {
            return idToken.getRawToken();
        }
        return null;
    }

    private String resolveEndSessionEndpoint() {
        final String configured = authConfig.getEndSessionUrl().orElse(null);
        if (configured != null) {
            return configured;
        }
        final OidcConfigurationMetadata metadata = resolveMetadata();
        if (metadata == null) {
            return null;
        }
        try {
            return metadata.getEndSessionUri();
        } catch (final RuntimeException e) {
            log.debug("OIDC discovery metadata unavailable during logout resolution: {}", e.getMessage());
            return null;
        }
    }

    private OidcConfigurationMetadata resolveMetadata() {
        if (securityIdentity != null) {
            final Object attr = securityIdentity.getAttribute(CONFIG_METADATA_ATTRIBUTE);
            if (attr instanceof OidcConfigurationMetadata meta) {
                return meta;
            }
        }
        if (metadataInstance == null) {
            return null;
        }
        try {
            return metadataInstance.isResolvable() ? metadataInstance.get() : null;
        } catch (final RuntimeException e) {
            log.debug("OIDC discovery metadata unavailable during logout resolution: {}", e.getMessage());
            return null;
        }
    }

    private void performLocalLogout() {
        if (isAnonymous() || oidcSessionInstance == null) {
            return;
        }
        try {
            if (oidcSessionInstance.isResolvable()) {
                final OidcSession session = oidcSessionInstance.get();
                if (session != null) {
                    session.logout().await().indefinitely();
                }
            }
        } catch (final Exception e) {
            log.warn("Could not invalidate OIDC session cleanly during logout: {}", e.getMessage());
        }
    }

    private String buildLogoutUrl(final String endSessionEndpoint,
                                  final String rawIdToken,
                                  final UriInfo uriInfo,
                                  final HttpHeaders headers) {
        if (endSessionEndpoint == null || endSessionEndpoint.isBlank()) {
            return "/";
        }
        final HttpUrl parsed = HttpUrl.parse(endSessionEndpoint);
        if (parsed == null) {
            log.warn("Ignoring malformed OIDC end-session endpoint URL; falling back to local logout.");
            return "/";
        }
        final String postLogoutRedirect = resolveExternalBaseUrl(uriInfo, headers) + "/";
        final HttpUrl.Builder builder = parsed.newBuilder()
                .addQueryParameter(authConfig.getEffectivePostLogoutUriParam(), postLogoutRedirect);

        final AuthProviderType providerType = authConfig.getProviderType();
        if (providerType.requiresClientIdOnLogout()) {
            authConfig.getClientId().ifPresent(id -> builder.addQueryParameter("client_id", id));
        } else if (rawIdToken != null) {
            builder.addQueryParameter("id_token_hint", rawIdToken);
        }
        return builder.build().toString();
    }

    private String resolveExternalBaseUrl(final UriInfo uriInfo, final HttpHeaders headers) {
        final String explicit = authConfig.getPublicUrl().orElse(null);
        if (explicit != null) {
            return explicit;
        }
        final URI baseUri = uriInfo != null ? uriInfo.getBaseUri() : null;
        final String scheme = firstNonBlank(
                firstHeaderValue(headers, "X-Forwarded-Proto"),
                baseUri != null ? baseUri.getScheme() : null,
                "http");
        final String host = firstNonBlank(
                firstHeaderValue(headers, "X-Forwarded-Host"),
                firstHeaderValue(headers, HttpHeaders.HOST),
                baseUri != null ? baseUri.getAuthority() : null,
                "localhost");
        return scheme + "://" + host;
    }

    private static JsonWebToken resolveToken(final Instance<JsonWebToken> instance) {
        if (instance == null) {
            return null;
        }
        try {
            if (!instance.isResolvable()) {
                return null;
            }
            final JsonWebToken token = instance.get();
            return (token != null && token.getClaimNames() != null) ? token : null;
        } catch (final RuntimeException e) {
            return null;
        }
    }

    private static String resolveClaimInOrder(final JsonWebToken primary,
                                              final JsonWebToken secondary,
                                              final List<String> claimOrder) {
        for (final String claimName : claimOrder) {
            final String value = firstNonBlank(claimAsString(primary, claimName), claimAsString(secondary, claimName));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String claimAsString(final JsonWebToken token, final String claimName) {
        if (token == null || claimName == null) {
            return null;
        }
        final Object raw = token.getClaim(claimName);
        if (raw == null) {
            return null;
        }
        final String text = raw.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static String firstHeaderValue(final HttpHeaders headers, final String name) {
        if (headers == null || name == null) {
            return null;
        }
        final String value = headers.getHeaderString(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        final int commaIdx = value.indexOf(',');
        final String first = commaIdx >= 0 ? value.substring(0, commaIdx) : value;
        final String trimmed = first.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(final String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (final String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }
}
