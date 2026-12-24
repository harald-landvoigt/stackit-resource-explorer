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
 */
@Provider
@PreMatching
@Priority(Priorities.AUTHORIZATION)
public class AuthRequestFilter implements ContainerRequestFilter {

    private final AuthConfig authConfig;
    private final SecurityIdentity securityIdentity;

    @Inject
    public AuthRequestFilter(final AuthConfig authConfig, final SecurityIdentity securityIdentity) {
        this.authConfig = authConfig;
        this.securityIdentity = securityIdentity;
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
            requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                    .type(MediaType.APPLICATION_JSON)
                    .entity(Map.of("error", "Authentication required"))
                    .build());
        }
    }

    static boolean isProtectedPath(final String rawPath) {
        if (rawPath == null) {
            return false;
        }
        final String normalized = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        return "resources".equals(normalized) || normalized.startsWith("resources/")
                || "mcp".equals(normalized) || normalized.startsWith("mcp/");
    }
}
