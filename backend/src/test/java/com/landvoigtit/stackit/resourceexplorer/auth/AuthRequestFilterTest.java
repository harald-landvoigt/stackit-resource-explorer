package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AuthRequestFilterTest {

    private static AuthConfig authConfig(final boolean enabled) {
        return new AuthConfig(
                enabled, "generic", Optional.empty(), Optional.of("https://idp.example.com"),
                Optional.of("client-id"), Optional.empty(), "openid", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
    }

    @Test
    public void testAllowsRequestsWhenDisabled() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = new AuthRequestFilter(authConfig(false), anonymous);

        final ContainerRequestContext ctx = mockContext("/resources");
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
    }

    @Test
    public void testAbortsUnauthenticatedProtectedResourceRequestsWith401Json() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = new AuthRequestFilter(authConfig(true), anonymous);

        for (final String path : new String[]{"resources", "/resources", "/resources/billing-summary", "/resources/access-issues", "/resources/123", "mcp", "/mcp", "/mcp/"}) {
            final ContainerRequestContext ctx = mockContext(path);
            filter.filter(ctx);
            final ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
            verify(ctx).abortWith(captor.capture());
            assertEquals(401, captor.getValue().getStatus());
            assertEquals(Map.of("error", "Authentication required"), captor.getValue().getEntity());
        }
    }

    @Test
    public void testPermitsAuthRoutesAndAuthenticatedRequests() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter anonFilter = new AuthRequestFilter(authConfig(true), anonymous);

        final ContainerRequestContext authMeCtx = mockContext("/auth/me");
        anonFilter.filter(authMeCtx);
        verify(authMeCtx, never()).abortWith(any());

        final SecurityIdentity authed = mock(SecurityIdentity.class);
        when(authed.isAnonymous()).thenReturn(false);
        final AuthRequestFilter authedFilter = new AuthRequestFilter(authConfig(true), authed);
        final ContainerRequestContext resCtx = mockContext("/resources");
        authedFilter.filter(resCtx);
        verify(resCtx, never()).abortWith(any());
    }

    private static ContainerRequestContext mockContext(final String path) {
        final ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        final UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getPath()).thenReturn(path);
        when(ctx.getUriInfo()).thenReturn(uriInfo);
        return ctx;
    }
}
