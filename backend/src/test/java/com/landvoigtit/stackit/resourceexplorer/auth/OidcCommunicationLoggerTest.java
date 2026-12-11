package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.oidc.SecurityEvent;
import io.quarkus.oidc.common.OidcRequestContextProperties;
import io.quarkus.oidc.common.OidcRequestFilter;
import io.quarkus.oidc.common.OidcResponseFilter;
import io.quarkus.security.identity.SecurityIdentity;
import io.vertx.core.http.HttpMethod;
import io.vertx.mutiny.core.MultiMap;
import io.vertx.mutiny.core.buffer.Buffer;
import io.vertx.mutiny.ext.web.client.HttpRequest;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OidcCommunicationLoggerTest {

    private final OidcCommunicationLogger logger = new OidcCommunicationLogger();

    @Test
    void testResolveSanitizedTargetStripsQueryAndOmitsDefaultPorts() {
        @SuppressWarnings("unchecked")
        final HttpRequest<Buffer> httpsRequest = mock(HttpRequest.class);
        when(httpsRequest.ssl()).thenReturn(true);
        when(httpsRequest.host()).thenReturn("sso.example.com");
        when(httpsRequest.port()).thenReturn(443);
        when(httpsRequest.uri()).thenReturn("/realms/main/protocol/openid-connect/token?code=secret");

        assertEquals(
                "https://sso.example.com/realms/main/protocol/openid-connect/token",
                OidcCommunicationLogger.resolveSanitizedTarget(httpsRequest));

        @SuppressWarnings("unchecked")
        final HttpRequest<Buffer> customPortRequest = mock(HttpRequest.class);
        when(customPortRequest.ssl()).thenReturn(false);
        when(customPortRequest.host()).thenReturn("keycloak");
        when(customPortRequest.port()).thenReturn(8180);
        when(customPortRequest.uri()).thenReturn("/realms/stackit-explorer/.well-known/openid-configuration");

        assertEquals(
                "http://keycloak:8180/realms/stackit-explorer/.well-known/openid-configuration",
                OidcCommunicationLogger.resolveSanitizedTarget(customPortRequest));
    }

    @Test
    void testExtractSafeGrantTypeOnlyReturnsGrantType() {
        final Buffer body = Buffer.buffer("grant_type=authorization_code&code=super-secret-code&client_secret=top-secret");
        assertEquals("authorization_code", OidcCommunicationLogger.extractSafeGrantType(body));

        final Buffer refreshBody = Buffer.buffer("refresh_token=secret-rt&grant_type=refresh_token");
        assertEquals("refresh_token", OidcCommunicationLogger.extractSafeGrantType(refreshBody));

        assertNull(OidcCommunicationLogger.extractSafeGrantType(Buffer.buffer("client_secret=top-secret")));
        assertNull(OidcCommunicationLogger.extractSafeGrantType(null));
    }

    @Test
    void testRequestAndResponseFiltersPopulateContextAndHandleStatusCodes() {
        @SuppressWarnings("unchecked")
        final HttpRequest<Buffer> request = mock(HttpRequest.class);
        when(request.method()).thenReturn(HttpMethod.POST);
        when(request.ssl()).thenReturn(true);
        when(request.host()).thenReturn("sso.example.com");
        when(request.port()).thenReturn(443);
        when(request.uri()).thenReturn("/realms/main/protocol/openid-connect/token");

        final OidcRequestContextProperties props = new OidcRequestContextProperties();
        final Buffer body = Buffer.buffer("grant_type=authorization_code&client_secret=do-not-log");

        logger.filter(new OidcRequestFilter.OidcRequestFilterContext(request, body, props))
                .await().indefinitely();

        assertNotNull(props.get(OidcCommunicationLogger.PROP_START_NANOS, Long.class));
        assertEquals("POST", props.getString(OidcCommunicationLogger.PROP_METHOD));
        assertEquals(
                "https://sso.example.com/realms/main/protocol/openid-connect/token",
                props.getString(OidcCommunicationLogger.PROP_TARGET));
        assertEquals("authorization_code", props.getString(OidcCommunicationLogger.PROP_GRANT_TYPE));

        logger.filter(new OidcResponseFilter.OidcResponseFilterContext(props, 200, MultiMap.caseInsensitiveMultiMap(), null))
                .await().indefinitely();
        logger.filter(new OidcResponseFilter.OidcResponseFilterContext(props, 401, MultiMap.caseInsensitiveMultiMap(), null))
                .await().indefinitely();
    }

    @Test
    void testSecurityEventObserverHandlesLifecycleEvents() {
        final SecurityIdentity identity = mock(SecurityIdentity.class);
        final Principal principal = () -> "alice";
        when(identity.isAnonymous()).thenReturn(false);
        when(identity.getPrincipal()).thenReturn(principal);

        logger.onSecurityEvent(new SecurityEvent(SecurityEvent.Type.OIDC_LOGIN, identity));
        logger.onSecurityEvent(new SecurityEvent(SecurityEvent.Type.OIDC_SESSION_REFRESHED, identity));
        logger.onSecurityEvent(new SecurityEvent(SecurityEvent.Type.OIDC_SERVER_NOT_AVAILABLE,
                Map.of(SecurityEvent.AUTH_SERVER_URL, "https://sso.example.com/realms/main")));
        logger.onSecurityEvent(null);
    }
}
