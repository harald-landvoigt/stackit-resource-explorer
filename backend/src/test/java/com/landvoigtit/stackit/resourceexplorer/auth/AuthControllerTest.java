package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.OidcConfigurationMetadata;
import io.quarkus.oidc.OidcSession;
import io.quarkus.security.identity.SecurityIdentity;
import io.smallrye.mutiny.Uni;
import jakarta.enterprise.inject.Instance;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.security.Principal;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AuthControllerTest {

    private static AuthConfig buildConfig(final boolean enabled,
                                          final String provider,
                                          final Optional<String> endSessionUrl,
                                          final Optional<String> publicUrl) {
        return new AuthConfig(
                enabled, provider, Optional.empty(), Optional.of("https://idp.example.com"),
                Optional.of("my-client-id"), Optional.empty(), "openid profile email", true,
                Optional.empty(), endSessionUrl, Optional.empty(), Optional.empty(), false, publicUrl);
    }

    @Test
    public void testMeWhenDisabled() {
        final AuthConfig config = buildConfig(false, "generic", Optional.empty(), Optional.empty());
        final AuthController controller = new AuthController(
                config, null, null, null, null, null, new ExternalBaseUrlResolver(config));
        final AuthStatusDto dto = controller.me();
        assertFalse(dto.authEnabled());
        assertFalse(dto.authenticated());
        assertNull(dto.providerName());
        assertNull(dto.user());
    }

    @Test
    public void testMeWhenEnabledAndAnonymous() {
        final SecurityIdentity anonymous = mock(SecurityIdentity.class);
        when(anonymous.isAnonymous()).thenReturn(true);
        final AuthConfig config = buildConfig(true, "entra", Optional.empty(), Optional.empty());
        final AuthController controller = new AuthController(
                config, anonymous, null, null, null, null, new ExternalBaseUrlResolver(config));

        final AuthStatusDto dto = controller.me();
        assertTrue(dto.authEnabled());
        assertFalse(dto.authenticated());
        assertEquals("Microsoft Entra ID", dto.providerName());
        assertNull(dto.user());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testMeExtractsUserClaimsWithProviderPrecedence() {
        final SecurityIdentity identity = mock(SecurityIdentity.class);
        when(identity.isAnonymous()).thenReturn(false);
        final Principal principal = () -> "sub-123";
        when(identity.getPrincipal()).thenReturn(principal);

        final JsonWebToken idToken = mock(JsonWebToken.class);
        when(idToken.getClaimNames()).thenReturn(Set.of("sub", "upn", "email"));
        when(idToken.getClaim("sub")).thenReturn("sub-123");
        when(idToken.getClaim("upn")).thenReturn("alice@corp.example");
        when(idToken.getClaim("email")).thenReturn("alice.corp@example.com");

        final Instance<JsonWebToken> idTokenInst = mock(Instance.class);
        when(idTokenInst.isResolvable()).thenReturn(true);
        when(idTokenInst.get()).thenReturn(idToken);

        final AuthConfig config = buildConfig(true, "entra", Optional.empty(), Optional.empty());
        final AuthController entraController = new AuthController(
                config, identity, null, null, idTokenInst, null, new ExternalBaseUrlResolver(config));

        final AuthStatusDto dto = entraController.me();
        assertTrue(dto.authenticated());
        assertNotNull(dto.user());
        assertEquals("sub-123", dto.user().subject());
        assertEquals("alice@corp.example", dto.user().displayName());
        assertEquals("alice.corp@example.com", dto.user().email());
    }

    @Test
    public void testLoginSanitizesReturnTo() {
        final AuthConfig config = buildConfig(true, "keycloak", Optional.empty(), Optional.empty());
        final AuthController controller = new AuthController(
                config, null, null, null, null, null, new ExternalBaseUrlResolver(config));

        final Response safe = controller.login("/?q=ske&tab=access");
        assertEquals(303, safe.getStatus());
        assertEquals(URI.create("/?q=ske&tab=access"), safe.getLocation());

        final Response unsafe = controller.login("https://evil.example.com");
        assertEquals(303, unsafe.getStatus());
        assertEquals(URI.create("/"), unsafe.getLocation());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testLogoutStandardOidcAndCognito() {
        final SecurityIdentity identity = mock(SecurityIdentity.class);
        when(identity.isAnonymous()).thenReturn(false);

        final OidcSession oidcSession = mock(OidcSession.class);
        when(oidcSession.logout()).thenReturn(Uni.createFrom().voidItem());
        final Instance<OidcSession> sessionInst = mock(Instance.class);
        when(sessionInst.isResolvable()).thenReturn(true);
        when(sessionInst.get()).thenReturn(oidcSession);

        final OidcConfigurationMetadata metadata = mock(OidcConfigurationMetadata.class);
        when(metadata.getEndSessionUri()).thenReturn("https://sso.example.com/realms/main/protocol/openid-connect/logout");
        when(identity.getAttribute("configuration-metadata")).thenReturn(metadata);

        final JsonWebToken idToken = mock(JsonWebToken.class);
        when(idToken.getClaimNames()).thenReturn(Set.of("sub"));
        when(idToken.getRawToken()).thenReturn("raw-id-jwt");
        final Instance<JsonWebToken> idTokenInst = mock(Instance.class);
        when(idTokenInst.isResolvable()).thenReturn(true);
        when(idTokenInst.get()).thenReturn(idToken);

        final UriInfo uriInfo = mock(UriInfo.class);
        when(uriInfo.getBaseUri()).thenReturn(URI.create("http://localhost:8081/"));
        final MultivaluedHashMap<String, String> requestHeaders = new MultivaluedHashMap<>();
        requestHeaders.putSingle("X-Forwarded-Proto", "https");
        requestHeaders.putSingle("X-Forwarded-Host", "explorer.example.com");
        final HttpHeaders headers = mock(HttpHeaders.class);
        when(headers.getRequestHeaders()).thenReturn(requestHeaders);

        final AuthConfig keycloakConfig = buildConfig(true, "keycloak", Optional.empty(), Optional.empty());
        final AuthController keycloakController = new AuthController(
                keycloakConfig, identity, sessionInst, null, idTokenInst, null, new ExternalBaseUrlResolver(keycloakConfig));

        final LogoutResponseDto kcLogout = keycloakController.logout(uriInfo, headers);
        verify(oidcSession).logout();
        assertTrue(kcLogout.logoutUrl().startsWith("https://sso.example.com/realms/main/protocol/openid-connect/logout?"));
        assertTrue(kcLogout.logoutUrl().contains("post_logout_redirect_uri=https%3A%2F%2Fexplorer.example.com%2F"));
        assertTrue(kcLogout.logoutUrl().contains("id_token_hint=raw-id-jwt"));

        final AuthConfig cognitoConfig = buildConfig(true, "cognito",
                Optional.of("https://my-app.auth.eu-central-1.amazoncognito.com/logout"),
                Optional.of("https://explorer.example.com"));
        final AuthController cognitoController = new AuthController(
                cognitoConfig, identity, sessionInst, null, idTokenInst, null, new ExternalBaseUrlResolver(cognitoConfig));

        final LogoutResponseDto cogLogout = cognitoController.logout(uriInfo, headers);
        assertTrue(cogLogout.logoutUrl().startsWith("https://my-app.auth.eu-central-1.amazoncognito.com/logout?"));
        assertTrue(cogLogout.logoutUrl().contains("logout_uri=https%3A%2F%2Fexplorer.example.com%2F"));
        assertTrue(cogLogout.logoutUrl().contains("client_id=my-client-id"));
        assertFalse(cogLogout.logoutUrl().contains("id_token_hint="));
    }
}
