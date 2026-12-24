package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.OidcConfigurationMetadata;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RFC 9728 (OAuth 2.0 Protected Resource Metadata) discovery endpoints for the MCP server.
 * <p>
 * These endpoints are intentionally unauthenticated so MCP clients (Antigravity, Claude Code,
 * VS Code, Cursor, ...) can discover how to sign in via browser redirect + PKCE instead of
 * manually copied, short-lived Bearer JWTs. They return {@code 404} when authentication is
 * disabled ({@code STACKIT_AUTH_ENABLED=false}) and {@code 200} JSON metadata when enabled.
 */
@Path("/.well-known/oauth-protected-resource")
@Produces(MediaType.APPLICATION_JSON)
@Slf4j
public class ProtectedResourceMetadataController {

    public static final String MCP_RESOURCE_PATH = "/mcp";

    private final AuthConfig authConfig;
    private final ExternalBaseUrlResolver externalBaseUrlResolver;
    private final Instance<OidcConfigurationMetadata> metadataInstance;

    @Inject
    public ProtectedResourceMetadataController(final AuthConfig authConfig,
                                               final ExternalBaseUrlResolver externalBaseUrlResolver,
                                               final Instance<OidcConfigurationMetadata> metadataInstance) {
        this.authConfig = authConfig;
        this.externalBaseUrlResolver = externalBaseUrlResolver;
        this.metadataInstance = metadataInstance;
    }

    /**
     * Server-wide protected resource metadata (RFC 9728, no path suffix).
     *
     * @param uriInfo current request URI info
     * @param headers current request headers
     * @return {@code 404} when auth is disabled, otherwise {@code 200} metadata JSON
     */
    @GET
    public Response root(@Context final UriInfo uriInfo, @Context final HttpHeaders headers) {
        return metadata(uriInfo, headers, "");
    }

    /**
     * Metadata for the MCP protected resource ({@code <baseUrl>/mcp}), referenced by the
     * {@code WWW-Authenticate} header that {@link AuthRequestFilter} sends on unauthenticated
     * {@code /mcp} responses.
     *
     * @param uriInfo current request URI info
     * @param headers current request headers
     * @return {@code 404} when auth is disabled, otherwise {@code 200} metadata JSON
     */
    @GET
    @Path(MCP_RESOURCE_PATH)
    public Response mcp(@Context final UriInfo uriInfo, @Context final HttpHeaders headers) {
        return metadata(uriInfo, headers, MCP_RESOURCE_PATH);
    }

    private Response metadata(final UriInfo uriInfo, final HttpHeaders headers, final String resourcePath) {
        if (authConfig == null || !authConfig.isEnabled()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        final String baseUrl = externalBaseUrlResolver.resolve(uriInfo,
                headers != null ? headers.getRequestHeaders() : null);
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("resource", baseUrl + resourcePath);
        body.put("authorization_servers", List.of(resolveAuthorizationServer()));
        body.put("scopes_supported", authConfig.getParsedScopes());
        body.put("bearer_methods_supported", List.of("header"));
        return Response.ok(body, MediaType.APPLICATION_JSON).build();
    }

    /**
     * Prefers the browser-reachable {@code issuer} advertised in the IdP's OIDC discovery
     * metadata (which may differ from the internal {@code STACKIT_AUTH_ISSUER_URL}, e.g.
     * {@code http://localhost:8180/...} instead of {@code http://keycloak:8180/...} in local
     * Docker Compose), falling back to the configured issuer URL.
     *
     * @return authorization server issuer URL
     */
    private String resolveAuthorizationServer() {
        final OidcConfigurationMetadata metadata = resolveMetadata();
        if (metadata != null) {
            try {
                final String issuer = metadata.getIssuer();
                if (issuer != null && !issuer.isBlank()) {
                    return issuer.trim();
                }
            } catch (final RuntimeException e) {
                log.debug("OIDC discovery metadata issuer unavailable; falling back to configured issuer URL: {}",
                        e.getMessage());
            }
        }
        return authConfig.getIssuerUrl().orElse("");
    }

    private OidcConfigurationMetadata resolveMetadata() {
        if (metadataInstance == null) {
            return null;
        }
        try {
            return metadataInstance.isResolvable() ? metadataInstance.get() : null;
        } catch (final RuntimeException e) {
            log.debug("OIDC discovery metadata unavailable: {}", e.getMessage());
            return null;
        }
    }
}
