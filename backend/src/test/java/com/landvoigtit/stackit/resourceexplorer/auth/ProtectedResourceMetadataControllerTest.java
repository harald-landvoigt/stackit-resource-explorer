package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.OidcConfigurationMetadata;
import jakarta.enterprise.inject.Instance;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ProtectedResourceMetadataControllerTest {

    private static AuthConfig authConfig(final boolean enabled) {
        return new AuthConfig(
                enabled, "generic", Optional.empty(), Optional.of("https://idp.example.com/realms/main"),
                Optional.of("client-id"), Optional.empty(), "openid profile email", true, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), false, Optional.empty());
    }

    private static UriInfo uriInfo() {
        final UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getBaseUri()).thenReturn(URI.create("http://localhost:8080/"));
        return uriInfo;
    }

    private static HttpHeaders headers(final MultivaluedHashMap<String, String> requestHeaders) {
        final HttpHeaders headers = mock(HttpHeaders.class);
        when(headers.getRequestHeaders()).thenReturn(requestHeaders);
        return headers;
    }

    @SuppressWarnings("unchecked")
    private static Instance<OidcConfigurationMetadata> metadataInstance(final OidcConfigurationMetadata metadata) {
        final Instance<OidcConfigurationMetadata> instance = mock(Instance.class);
        if (metadata == null) {
            when(instance.isResolvable()).thenReturn(false);
        } else {
            when(instance.isResolvable()).thenReturn(true);
            when(instance.get()).thenReturn(metadata);
        }
        return instance;
    }

    private static ProtectedResourceMetadataController controller(final AuthConfig config,
                                                                  final Instance<OidcConfigurationMetadata> metadata) {
        return new ProtectedResourceMetadataController(config, new ExternalBaseUrlResolver(config), metadata);
    }

    @Test
    public void testReturns404WhenAuthDisabled() {
        final AuthConfig config = authConfig(false);
        final ProtectedResourceMetadataController controller = controller(config, metadataInstance(null));

        assertEquals(404, controller.root(uriInfo(), headers(new MultivaluedHashMap<>())).getStatus());
        assertEquals(404, controller.mcp(uriInfo(), headers(new MultivaluedHashMap<>())).getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testRootMetadataWhenEnabledPrefersDiscoveryIssuer() {
        final AuthConfig config = authConfig(true);
        final OidcConfigurationMetadata metadata = mock(OidcConfigurationMetadata.class);
        when(metadata.getIssuer()).thenReturn("http://localhost:8180/realms/stackit-explorer");
        final ProtectedResourceMetadataController controller = controller(config, metadataInstance(metadata));

        final Response response = controller.root(uriInfo(), headers(new MultivaluedHashMap<>()));
        assertEquals(200, response.getStatus());
        final Map<String, Object> body = (Map<String, Object>) response.getEntity();
        assertEquals("http://localhost:8080", body.get("resource"));
        assertEquals(List.of("http://localhost:8180/realms/stackit-explorer"), body.get("authorization_servers"));
        assertEquals(List.of("openid", "profile", "email"), body.get("scopes_supported"));
        assertEquals(List.of("header"), body.get("bearer_methods_supported"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testMcpMetadataResourceUsesForwardedHostProtoAndFallsBackToConfiguredIssuer() {
        final AuthConfig config = authConfig(true);
        final ProtectedResourceMetadataController controller = controller(config, metadataInstance(null));

        final MultivaluedHashMap<String, String> requestHeaders = new MultivaluedHashMap<>();
        requestHeaders.putSingle("X-Forwarded-Proto", "https");
        requestHeaders.putSingle("X-Forwarded-Host", "explorer.example.com");
        final Response response = controller.mcp(uriInfo(), headers(requestHeaders));
        assertEquals(200, response.getStatus());
        final Map<String, Object> body = (Map<String, Object>) response.getEntity();
        assertEquals("https://explorer.example.com/mcp", body.get("resource"));
        assertEquals(List.of("https://idp.example.com/realms/main"), body.get("authorization_servers"));
        assertEquals(List.of("header"), body.get("bearer_methods_supported"));
    }
}
