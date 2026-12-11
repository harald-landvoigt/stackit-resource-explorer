package com.landvoigtit.stackit.resourceexplorer.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OidcStartupReachabilityCheckTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void testDisabledAuthSkipsCheck() {
        final AuthConfig config = authConfig(false, null);
        final OidcStartupReachabilityCheck check = new OidcStartupReachabilityCheck(config, new ObjectMapper());
        assertFalse(check.checkReachability());
    }

    @Test
    void testValidDiscoveryDocumentReturnsTrue() throws IOException {
        final String baseUrl = startMockServer(200, issuer -> """
                {
                  "issuer": "%s",
                  "authorization_endpoint": "%s/protocol/openid-connect/auth",
                  "token_endpoint": "%s/protocol/openid-connect/token",
                  "jwks_uri": "%s/protocol/openid-connect/certs"
                }
                """.formatted(issuer, issuer, issuer, issuer));

        final OidcStartupReachabilityCheck check = new OidcStartupReachabilityCheck(
                authConfig(true, baseUrl), new ObjectMapper());
        assertTrue(check.checkReachability());
    }

    @Test
    void testIssuerMismatchReturnsFalseWithoutThrowing() throws IOException {
        final String baseUrl = startMockServer(200, issuer -> """
                {
                  "issuer": "https://other-idp.example.com/realms/wrong",
                  "authorization_endpoint": "%s/auth",
                  "token_endpoint": "%s/token",
                  "jwks_uri": "%s/certs"
                }
                """.formatted(issuer, issuer, issuer));

        final OidcStartupReachabilityCheck check = new OidcStartupReachabilityCheck(
                authConfig(true, baseUrl), new ObjectMapper());
        assertFalse(check.checkReachability());
    }

    @Test
    void testIncompleteDiscoveryOrHttpErrorReturnsFalse() throws IOException {
        final String notFoundUrl = startMockServer(404, issuer -> "{\"error\":\"not_found\"}");
        final OidcStartupReachabilityCheck check = new OidcStartupReachabilityCheck(
                authConfig(true, notFoundUrl), new ObjectMapper());
        assertFalse(check.checkReachability());
    }

    @Test
    void testUnreachableEndpointReturnsFalseWithoutThrowing() {
        final OidcStartupReachabilityCheck check = new OidcStartupReachabilityCheck(
                authConfig(true, "http://127.0.0.1:1/realms/unreachable"), new ObjectMapper());
        assertFalse(check.checkReachability());
    }

    private String startMockServer(final int statusCode,
                                   final java.util.function.Function<String, String> bodyProvider) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final int port = server.getAddress().getPort();
        final String issuer = "http://127.0.0.1:" + port + "/realms/test";
        server.createContext("/realms/test" + OidcStartupReachabilityCheck.WELL_KNOWN_PATH, exchange -> {
            final byte[] bytes = bodyProvider.apply(issuer).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusCode, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        return issuer;
    }

    private static AuthConfig authConfig(final boolean enabled, final String issuerUrl) {
        return new AuthConfig(
                enabled, "keycloak", Optional.empty(), Optional.ofNullable(issuerUrl),
                Optional.of("resource-explorer"), Optional.empty(), "openid profile email",
                true, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of("0123456789abcdef0123456789abcdef"), false, Optional.empty());
    }
}
