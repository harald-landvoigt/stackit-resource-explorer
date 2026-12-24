package com.landvoigtit.stackit.resourceexplorer.auth;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.oidc.server.OidcWiremockTestResource;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

@QuarkusTest
@TestProfile(AuthEnabledTestProfile.class)
public class AuthEnabledControllerTest {

    @Test
    public void testUnauthenticatedProtectedEndpointsReturn401JsonWithoutRedirect() {
        for (final String path : new String[]{"/resources", "/resources/billing-summary", "/resources/access-issues"}) {
            given()
                .redirects().follow(false)
                .when()
                .get(path)
                .then()
                .statusCode(401)
                .body("error", is("Authentication required"));
        }
    }

    @Test
    public void testUnauthenticatedMcpEndpointReturns401JsonWithoutRedirect() {
        given()
            .redirects().follow(false)
            .contentType(ContentType.JSON)
            .header("Accept", "application/json, text/event-stream")
            .body(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(401)
            .body("error", is("Authentication required"));
    }

    @Test
    public void testUnauthenticatedMcp401IncludesWwwAuthenticateResourceMetadataHeader() {
        given()
            .redirects().follow(false)
            .contentType(ContentType.JSON)
            .header("Accept", "application/json, text/event-stream")
            .body(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(401)
            .body("error", is("Authentication required"))
            .header("WWW-Authenticate", allOf(
                containsString("Bearer resource_metadata=\""),
                endsWith("/.well-known/oauth-protected-resource/mcp\"")));
    }

    @Test
    public void testUnauthenticatedMcp401WwwAuthenticateUsesForwardedHostAndProto() {
        given()
            .redirects().follow(false)
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .header("X-Forwarded-Host", "explorer.example.com")
            .header("X-Forwarded-Proto", "https")
            .body(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(401)
            .header("WWW-Authenticate", is(
                "Bearer resource_metadata=\"https://explorer.example.com/.well-known/oauth-protected-resource/mcp\""));
    }

    @Test
    public void testUnauthenticatedResources401HasNoWwwAuthenticateHeader() {
        given()
            .redirects().follow(false)
            .when()
            .get("/resources")
            .then()
            .statusCode(401)
            .body("error", is("Authentication required"))
            .header("WWW-Authenticate", nullValue());
    }

    @Test
    public void testProtectedResourceMetadataEndpointsWhenAuthEnabled() {
        given()
            .when()
            .get("/.well-known/oauth-protected-resource")
            .then()
            .statusCode(200)
            .contentType(ContentType.JSON)
            .body("resource", notNullValue())
            .body("authorization_servers", hasItem(endsWith("/realms/quarkus")))
            .body("scopes_supported", hasItem("openid"))
            .body("bearer_methods_supported", hasItem("header"));

        given()
            .when()
            .get("/.well-known/oauth-protected-resource/mcp")
            .then()
            .statusCode(200)
            .contentType(ContentType.JSON)
            .body("resource", endsWith("/mcp"))
            .body("authorization_servers.size()", is(1))
            .body("bearer_methods_supported[0]", is("header"));
    }

    @Test
    public void testProtectedResourceMetadataMcpUsesForwardedHostAndProto() {
        given()
            .header("X-Forwarded-Host", "explorer.example.com")
            .header("X-Forwarded-Proto", "https")
            .when()
            .get("/.well-known/oauth-protected-resource/mcp")
            .then()
            .statusCode(200)
            .body("resource", is("https://explorer.example.com/mcp"));
    }

    @Test
    public void testUnauthenticatedMeEndpointReturnsAuthEnabledFalseAuthenticated() {
        given()
            .when()
            .get("/auth/me")
            .then()
            .statusCode(200)
            .body("authEnabled", is(true))
            .body("authenticated", is(false))
            .body("providerName", is("Keycloak"));
    }

    @Test
    public void testUnauthenticatedLoginInitiatesPkceOidcRedirect() {
        given()
            .redirects().follow(false)
            .when()
            .get("/auth/login")
            .then()
            .statusCode(302)
            .header("Location", allOf(
                containsString("/auth/realms/quarkus"),
                containsString("code_challenge_method=S256")
            ));
    }

    @Test
    @TestSecurity(user = "alice@example.com")
    public void testAuthenticatedUserCanAccessProtectedEndpointsAndMe() {
        given()
            .when()
            .get("/auth/me")
            .then()
            .statusCode(200)
            .body("authEnabled", is(true))
            .body("authenticated", is(true))
            .body("user.subject", is("alice@example.com"));

        given()
            .when()
            .get("/resources")
            .then()
            .statusCode(200)
            .body("totalCount", notNullValue());

        given()
            .when()
            .get("/resources/billing-summary")
            .then()
            .statusCode(200);

        given()
            .when()
            .get("/resources/access-issues")
            .then()
            .statusCode(200);

        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json, text/event-stream")
            .body(Map.of("jsonrpc", "2.0", "id", 2, "method", "tools/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.tools.size()", org.hamcrest.Matchers.greaterThanOrEqualTo(1));

        given()
            .redirects().follow(false)
            .when()
            .queryParam("returnTo", "/resources")
            .get("/auth/login")
            .then()
            .statusCode(303)
            .header("Location", endsWith("/resources"));

        given()
            .redirects().follow(false)
            .when()
            .queryParam("returnTo", "https://evil.example.com")
            .get("/auth/login")
            .then()
            .statusCode(303)
            .header("Location", endsWith("/"));

        given()
            .when()
            .post("/auth/logout")
            .then()
            .statusCode(200)
            .body("logoutUrl", notNullValue());
    }

    @Test
    public void testHybridBearerJwtAuthenticatesResourcesAndMe() {
        final String bearerToken = OidcWiremockTestResource.getAccessToken("bob", Set.of("user"));
        given()
            .auth().oauth2(bearerToken)
            .when()
            .get("/resources")
            .then()
            .statusCode(200)
            .body("totalCount", notNullValue());

        given()
            .auth().oauth2(bearerToken)
            .when()
            .get("/auth/me")
            .then()
            .statusCode(200)
            .body("authenticated", is(true))
            .body("user.displayName", containsString("bob"));

        given()
            .auth().oauth2(bearerToken)
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of("jsonrpc", "2.0", "id", 3, "method", "ping"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result", notNullValue());
    }
}
