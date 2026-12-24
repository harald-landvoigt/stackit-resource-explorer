package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

import java.util.Map;

/**
 * Protects {@code /resources/**} and {@code /mcp/**} endpoints when OIDC authentication is enabled,
 * returning JSON {@code 401 Unauthorized} for unauthenticated requests. The MCP endpoint
 * exposes the same stored resource data as the REST endpoint, so it requires the same authentication.
 * <p>
 * Unauthenticated {@code /mcp} responses additionally carry a
 * {@code WWW-Authenticate: Bearer resource_metadata="..."} header (RFC 9728) pointing at the
 * OAuth 2.0 Protected Resource Metadata endpoint, so MCP clients can discover how to sign in
 * via browser redirect + PKCE. {@code /resources/**} responses are unchanged.
 */
@Provider
@PreMatching
@Priority(Priorities.AUTHORIZATION)
public class AuthRequestFilter implements ContainerRequestFilter {

    static final String WWW_AUTHENTICATE_HEADER = "WWW-Authenticate";
    static final String MCP_RESOURCE_METADATA_PATH = "/.well-known/oauth-protected-resource/mcp";

    private final AuthConfig authConfig;
    private final SecurityIdentity securityIdentity;
    private final ExternalBaseUrlResolver externalBaseUrlResolver;

    @Inject
    public AuthRequestFilter(final AuthConfig authConfig,
                             final SecurityIdentity securityIdentity,
                             final ExternalBaseUrlResolver externalBaseUrlResolver) {
        this.authConfig = authConfig;
        this.securityIdentity = securityIdentity;
        this.externalBaseUrlResolver = externalBaseUrlResolver;
    }

    @Override
    public void filter(final ContainerRequestContext requestContext) {
        if (authConfig == null || !authConfig.isEnabled()) {
            return;
        }
        final String rawPath = requestContext.getUriInfo() != null ? requestContext.getUriInfo().getPath() : null;
        if (!isProtectedPath(rawPath)) {
            return;
        }
        if (securityIdentity == null || securityIdentity.isAnonymous()) {
            requestContext.abortWith(unauthorizedResponse(requestContext, rawPath));
        }
    }

    private Response unauthorizedResponse(final ContainerRequestContext requestContext, final String rawPath) {
        final Response.ResponseBuilder builder = Response.status(Response.Status.UNAUTHORIZED)
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("error", "Authentication required"));
        if (isMcpPath(rawPath)) {
            final String baseUrl = externalBaseUrlResolver.resolve(requestContext.getUriInfo(), requestContext.getHeaders());
            builder.header(WWW_AUTHENTICATE_HEADER,
                    "Bearer resource_metadata=\"" + baseUrl + MCP_RESOURCE_METADATA_PATH + "\"");
        }
        return builder.build();
    }

    static boolean isProtectedPath(final String rawPath) {
        return isResourcesPath(rawPath) || isMcpPath(rawPath);
    }

    static boolean isMcpPath(final String rawPath) {
        if (rawPath == null) {
            return false;
        }
        final String normalized = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        return "mcp".equals(normalized) || normalized.startsWith("mcp/");
    }

    private static boolean isResourcesPath(final String rawPath) {
        if (rawPath == null) {
            return false;
        }
        final String normalized = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        return "resources".equals(normalized) || normalized.startsWith("resources/");
    }
}
