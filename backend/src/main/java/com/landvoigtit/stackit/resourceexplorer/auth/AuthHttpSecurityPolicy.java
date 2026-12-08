package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * Enforces OIDC login challenge only on {@code /auth/login*} routes when authentication is enabled.
 * Protected API routes ({@code /resources/**}) are permitted past the OIDC redirect policy so
 * {@link AuthRequestFilter} can return clean JSON {@code 401 Unauthorized} responses without XHR {@code 302} redirects.
 */
@ApplicationScoped
public class AuthHttpSecurityPolicy implements HttpSecurityPolicy {

    private final AuthConfig authConfig;

    @Inject
    public AuthHttpSecurityPolicy(final AuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    @Override
    public Uni<CheckResult> checkPermission(final RoutingContext request,
                                            final Uni<SecurityIdentity> identity,
                                            final AuthorizationRequestContext requestContext) {
        if (authConfig == null || !authConfig.isEnabled()) {
            return CheckResult.permit();
        }
        final String path = request != null ? request.normalizedPath() : null;
        if (isLoginPath(path)) {
            return identity.map(id -> (id == null || id.isAnonymous())
                    ? CheckResult.DENY
                    : CheckResult.PERMIT);
        }
        return CheckResult.permit();
    }

    private static boolean isLoginPath(final String path) {
        return "/auth/login".equals(path) || (path != null && path.startsWith("/auth/login/"));
    }
}
