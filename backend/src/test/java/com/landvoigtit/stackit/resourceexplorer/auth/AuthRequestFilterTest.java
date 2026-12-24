package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.security.identity.SecurityIdentity;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AuthRequestFilterTest {

    private static final String BASE_URL = "http://localhost:8080";
    private static final String EXPECTED_MCP_WWW_AUTHENTICATE =
            "Bearer resource_metadata=\"" + BASE_URL + AuthRequestFilter.MCP_RESOURCE_METADATA_PATH + "\"";

    private static AuthConfig authConfig(final boolean enabled) {
        return authConfig(enabled, Optional.empty());
    }

    private static AuthConfig authConfig(final boolean enabled, final Optional<String> publicUrl) {
        return new AuthConfig(
                enabled, "generic", Optional.empty(), Optional.of("https://idp.example.com"),
                Optional.of("client-id"), Optional.empty(), "openid", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, publicUrl);
    }

    private static AuthRequestFilter filter(final AuthConfig authConfig, final SecurityIdentity identity) {
        return new AuthRequestFilter(authConfig, identity, new ExternalBaseUrlResolver(authConfig));
    }

    @Test
    public void testAllowsRequestsWhenDisabled() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = filter(authConfig(false), anonymous);

        final ContainerRequestContext ctx = mockContext("/resources");
        filter.filter(ctx);
        verify(ctx, never()).abortWith(any());
    }

    @Test
    public void testAbortsUnauthenticatedResourceRequestsWith401JsonAndNoWwwAuthenticateHeader() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = filter(authConfig(true), anonymous);

        for (final String path : new String[]{"resources", "/resources", "/resources/billing-summary", "/resources/access-issues", "/resources/123"}) {
            final ContainerRequestContext ctx = mockContext(path);
            filter.filter(ctx);
            final ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
            verify(ctx).abortWith(captor.capture());
            assertEquals(401, captor.getValue().getStatus());
            assertEquals(Map.of("error", "Authentication required"), captor.getValue().getEntity());
            assertNull(captor.getValue().getHeaders().getFirst(AuthRequestFilter.WWW_AUTHENTICATE_HEADER),
                    "resources 401 responses must not carry WWW-Authenticate");
        }
    }

    @Test
    public void testAbortsUnauthenticatedMcpRequestsWith401JsonAndWwwAuthenticateHeader() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = filter(authConfig(true), anonymous);

        for (final String path : new String[]{"mcp", "/mcp", "/mcp/"}) {
            final ContainerRequestContext ctx = mockContext(path);
            filter.filter(ctx);
            final ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
            verify(ctx).abortWith(captor.capture());
            assertEquals(401, captor.getValue().getStatus());
            assertEquals(Map.of("error", "Authentication required"), captor.getValue().getEntity());
            assertEquals(EXPECTED_MCP_WWW_AUTHENTICATE,
                    String.valueOf(captor.getValue().getHeaders().getFirst(AuthRequestFilter.WWW_AUTHENTICATE_HEADER)));
        }
    }

    @Test
    public void testMcp401WwwAuthenticateUsesForwardedProtoAndHost() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter filter = filter(authConfig(true), anonymous);

        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("X-Forwarded-Proto", "https");
        headers.putSingle("X-Forwarded-Host", "explorer.example.com");
        final ContainerRequestContext ctx = mockContext("/mcp", headers);
        filter.filter(ctx);

        final ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
        verify(ctx).abortWith(captor.capture());
        assertEquals("Bearer resource_metadata=\"https://explorer.example.com"
                        + AuthRequestFilter.MCP_RESOURCE_METADATA_PATH + "\"",
                String.valueOf(captor.getValue().getHeaders().getFirst(AuthRequestFilter.WWW_AUTHENTICATE_HEADER)));
    }

    @Test
    public void testMcp401WwwAuthenticateUsesConfiguredPublicUrl() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthConfig config = authConfig(true, Optional.of("https://public.example.com"));
        final AuthRequestFilter filter = filter(config, anonymous);

        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("X-Forwarded-Proto", "http");
        headers.putSingle("X-Forwarded-Host", "ignored.example.com");
        final ContainerRequestContext ctx = mockContext("/mcp", headers);
        filter.filter(ctx);

        final ArgumentCaptor<Response> captor = ArgumentCaptor.forClass(Response.class);
        verify(ctx).abortWith(captor.capture());
        assertEquals("Bearer resource_metadata=\"https://public.example.com"
                        + AuthRequestFilter.MCP_RESOURCE_METADATA_PATH + "\"",
                String.valueOf(captor.getValue().getHeaders().getFirst(AuthRequestFilter.WWW_AUTHENTICATE_HEADER)));
    }

    @Test
    public void testPermitsAuthRoutesAndAuthenticatedRequests() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthRequestFilter anonFilter = filter(authConfig(true), anonymous);

        final ContainerRequestContext authMeCtx = mockContext("/auth/me");
        anonFilter.filter(authMeCtx);
        verify(authMeCtx, never()).abortWith(any());

        final ContainerRequestContext wellKnownCtx = mockContext("/.well-known/oauth-protected-resource/mcp");
        anonFilter.filter(wellKnownCtx);
        verify(wellKnownCtx, never()).abortWith(any());

        final SecurityIdentity authed = mock(SecurityIdentity.class);
        when(authed.isAnonymous()).thenReturn(false);
        final AuthRequestFilter authedFilter = filter(authConfig(true), authed);
        final ContainerRequestContext resCtx = mockContext("/resources");
        authedFilter.filter(resCtx);
        verify(resCtx, never()).abortWith(any());
    }

    private static ContainerRequestContext mockContext(final String path) {
        return mockContext(path, new MultivaluedHashMap<>());
    }

    private static ContainerRequestContext mockContext(final String path, final MultivaluedMap<String, String> headers) {
        final ContainerRequestContext ctx = mock(ContainerRequestContext.class);
        final UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getPath()).thenReturn(path);
        when(uriInfo.getBaseUri()).thenReturn(URI.create(BASE_URL + "/"));
        when(ctx.getUriInfo()).thenReturn(uriInfo);
        when(ctx.getHeaders()).thenReturn(headers);
        return ctx;
    }
}
