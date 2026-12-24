package com.landvoigtit.stackit.resourceexplorer.auth;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ExternalBaseUrlResolverTest {

    private static AuthConfig config(final Optional<String> publicUrl) {
        return new AuthConfig(
                true, "generic", Optional.empty(), Optional.of("https://idp.example.com"),
                Optional.of("client-id"), Optional.empty(), "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, publicUrl);
    }

    private static UriInfo uriInfo(final String baseUri) {
        final UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getBaseUri()).thenReturn(URI.create(baseUri));
        return uriInfo;
    }

    @Test
    public void testExplicitPublicUrlWinsOverHeadersAndBaseUri() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.of("https://explorer.example.com/")));
        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("X-Forwarded-Host", "other.example.com");
        headers.putSingle("X-Forwarded-Proto", "http");
        assertEquals("https://explorer.example.com", resolver.resolve(uriInfo("http://localhost:8080/"), headers));
    }

    @Test
    public void testForwardedProtoAndHostArePreferredOverHostHeaderAndBaseUri() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.empty()));
        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("X-Forwarded-Proto", "https");
        headers.putSingle("X-Forwarded-Host", "explorer.example.com");
        headers.putSingle("Host", "internal:8080");
        assertEquals("https://explorer.example.com", resolver.resolve(uriInfo("http://internal:8080/"), headers));
    }

    @Test
    public void testFirstValueOfCommaSeparatedForwardedHostWins() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.empty()));
        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("X-Forwarded-Proto", "https");
        headers.putSingle("X-Forwarded-Host", "a.example.com, b.example.com");
        assertEquals("https://a.example.com", resolver.resolve(uriInfo("http://localhost:8080/"), headers));
    }

    @Test
    public void testHostHeaderFallback() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.empty()));
        final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();
        headers.putSingle("Host", "internal:8080");
        assertEquals("http://internal:8080", resolver.resolve(uriInfo("http://localhost:9999/"), headers));
    }

    @Test
    public void testBaseUriFallback() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.empty()));
        assertEquals("https://api.example.com:8443", resolver.resolve(uriInfo("https://api.example.com:8443/"), new MultivaluedHashMap<>()));
    }

    @Test
    public void testDefaultsWhenNothingAvailable() {
        final ExternalBaseUrlResolver resolver = new ExternalBaseUrlResolver(config(Optional.empty()));
        assertEquals("http://localhost", resolver.resolve(null, null));
    }
}
