package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityPolicy.CheckResult;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AuthHttpSecurityPolicyTest {

    private static AuthConfig authConfig(final boolean enabled) {
        return new AuthConfig(
                enabled, "generic", Optional.empty(), Optional.of("https://idp.example.com"),
                Optional.of("client-id"), Optional.empty(), "openid", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
    }

    @Test
    public void testPermitsAllWhenDisabled() {
        final AuthHttpSecurityPolicy policy = new AuthHttpSecurityPolicy(authConfig(false));
        final RoutingContext ctx = mock(RoutingContext.class);
        when(ctx.normalizedPath()).thenReturn("/auth/login");

        final CheckResult result = policy.checkPermission(ctx, Uni.createFrom().nullItem(), null).await().indefinitely();
        assertTrue(result.isPermitted());
    }

    @Test
    public void testDeniesAnonymousOnLoginPathAndPermitsAuthenticatedAndApiPaths() {
        final AuthHttpSecurityPolicy policy = new AuthHttpSecurityPolicy(authConfig(true));

        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);

        final SecurityIdentity authenticated = mock(SecurityIdentity.class);
        when(authenticated.isAnonymous()).thenReturn(false);

        final RoutingContext loginCtx = mock(RoutingContext.class);
        when(loginCtx.normalizedPath()).thenReturn("/auth/login");

        final CheckResult anonLogin = policy.checkPermission(loginCtx, Uni.createFrom().item(anonymous), null)
                .await().indefinitely();
        assertFalse(anonLogin.isPermitted());

        final CheckResult authedLogin = policy.checkPermission(loginCtx, Uni.createFrom().item(authenticated), null)
                .await().indefinitely();
        assertTrue(authedLogin.isPermitted());

        final RoutingContext apiCtx = mock(RoutingContext.class);
        when(apiCtx.normalizedPath()).thenReturn("/resources");
        final CheckResult anonApi = policy.checkPermission(apiCtx, Uni.createFrom().item(anonymous), null)
                .await().indefinitely();
        assertTrue(anonApi.isPermitted());

        final RoutingContext meCtx = mock(RoutingContext.class);
        when(meCtx.normalizedPath()).thenReturn("/auth/me");
        final CheckResult anonMe = policy.checkPermission(meCtx, Uni.createFrom().item(anonymous), null)
                .await().indefinitely();
        assertTrue(anonMe.isPermitted());
    }
}
