package com.landvoigtit.stackit.resourceexplorer.mcp;

import com.landvoigtit.stackit.resourceexplorer.persistence.StackitEntity;
import com.landvoigtit.stackit.resourceexplorer.persistence.StackitResourceRepository;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.hasItems;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;

@QuarkusTest
public class McpControllerTest {

    @Inject
    StackitResourceRepository repository;

    private static Map<String, Object> request(final Object id, final String method) {
        return Map.of("jsonrpc", "2.0", "id", id, "method", method);
    }

    @Test
    public final void testInitializeNegotiatesProtocolVersion() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json, text/event-stream")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 1,
                    "method", "initialize",
                    "params", Map.of(
                            "protocolVersion", "2025-06-18",
                            "capabilities", Map.of(),
                            "clientInfo", Map.of("name", "test-client", "version", "0.0.1"))))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("jsonrpc", is("2.0"))
            .body("id", is(1))
            .body("result.protocolVersion", is("2025-06-18"))
            .body("result.serverInfo.name", notNullValue())
            .body("result.serverInfo.version", notNullValue())
            .body("result.capabilities.tools.listChanged", is(false))
            .body("result.capabilities.prompts.listChanged", is(false));
    }

    @Test
    public final void testInitializeFallsBackToLatestSupportedVersion() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", "abc",
                    "method", "initialize",
                    "params", Map.of("protocolVersion", "1999-01-01", "capabilities", Map.of(), "clientInfo", Map.of())))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.protocolVersion", is(McpServerService.PROTOCOL_VERSION));
    }

    @Test
    public final void testToolsListExposesResourceQueryTools() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(request(2, "tools/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.tools.size()", is(4))
            .body("result.tools.name", hasItems(
                    McpToolService.TOOL_SEARCH_RESOURCES,
                    McpToolService.TOOL_GET_RESOURCE,
                    McpToolService.TOOL_BILLING_SUMMARY,
                    McpToolService.TOOL_ACCESS_ISSUES));
    }

    @Test
    public final void testToolsCallSearchResources() {
        final UUID id = UUID.randomUUID();
        final StackitEntity entity = new StackitEntity();
        entity.setId(id);
        entity.setResourceId("mcp-search-" + id);
        entity.setName("mcp-gateway-service");
        entity.setType("compute");
        entity.setStatus("ACTIVE");
        entity.setRegion("eu01");
        entity.setProjectId("proj-mcp");
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        repository.persistOrUpdate(entity);

        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 3,
                    "method", "tools/call",
                    "params", Map.of(
                            "name", McpToolService.TOOL_SEARCH_RESOURCES,
                            "arguments", Map.of("q", "mcp-gateway-service"))))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.isError", is(false))
            .body("result.structuredContent.totalCount", greaterThanOrEqualTo(1))
            .body("result.structuredContent.resources.size()", greaterThanOrEqualTo(1))
            .body("result.content[0].type", is("text"));
    }

    @Test
    public final void testToolsCallGetResourceFoundAndNotFound() {
        final UUID id = UUID.randomUUID();
        final StackitEntity entity = new StackitEntity();
        entity.setId(id);
        entity.setResourceId("mcp-get-" + id);
        entity.setName("mcp-database");
        entity.setType("database");
        entity.setStatus("RUNNING");
        entity.setRegion("eu01");
        entity.setProjectId("proj-mcp");
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        entity.setData(Map.of("version", "16"));
        repository.persistOrUpdate(entity);

        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 4,
                    "method", "tools/call",
                    "params", Map.of(
                            "name", McpToolService.TOOL_GET_RESOURCE,
                            "arguments", Map.of("id", id.toString()))))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.isError", is(false))
            .body("result.structuredContent.id", is(id.toString()))
            .body("result.structuredContent.name", is("mcp-database"));

        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 5,
                    "method", "tools/call",
                    "params", Map.of(
                            "name", McpToolService.TOOL_GET_RESOURCE,
                            "arguments", Map.of("id", UUID.randomUUID().toString()))))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.isError", is(true));
    }

    @Test
    public final void testToolsCallBillingSummaryAndAccessIssues() {
        for (final String tool : List.of(McpToolService.TOOL_BILLING_SUMMARY, McpToolService.TOOL_ACCESS_ISSUES)) {
            given()
                .contentType(ContentType.JSON)
                .header("Accept", "application/json")
                .body(Map.of(
                        "jsonrpc", "2.0",
                        "id", 6,
                        "method", "tools/call",
                        "params", Map.of("name", tool, "arguments", Map.of())))
                .when()
                .post("/mcp")
                .then()
                .statusCode(200)
                .body("result.isError", is(false))
                .body("result.structuredContent", notNullValue());
        }
    }

    @Test
    public final void testToolsCallUnknownToolReturnsInvalidParams() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 7,
                    "method", "tools/call",
                    "params", Map.of("name", "no_such_tool", "arguments", Map.of())))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("error.code", is(-32602));
    }

    @Test
    public final void testPromptsListAndGetSkills() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(request(8, "prompts/list"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.prompts.size()", is(3))
            .body("result.prompts.name", hasItems(
                    McpPromptService.SKILL_RESOURCE_OVERVIEW,
                    McpPromptService.SKILL_BILLING_REPORT,
                    McpPromptService.SKILL_ACCESS_ISSUES_REPORT));

        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of(
                    "jsonrpc", "2.0",
                    "id", 9,
                    "method", "prompts/get",
                    "params", Map.of(
                            "name", McpPromptService.SKILL_RESOURCE_OVERVIEW,
                            "arguments", Map.of("query", "database"))))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("result.messages[0].role", is("user"))
            .body("result.messages[0].content.type", is("text"))
            .body("result.messages[0].content.text", org.hamcrest.Matchers.containsString(McpToolService.TOOL_SEARCH_RESOURCES));
    }

    @Test
    public final void testUnknownMethodReturnsMethodNotFound() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(request(10, "resources/subscribe"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("error.code", is(-32601));
    }

    @Test
    public final void testNotificationReturns202WithoutBody() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(202)
            .body(is(""));
    }

    @Test
    public final void testBatchRequest() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "application/json")
            .body(List.of(
                    request(11, "ping"),
                    Map.of("jsonrpc", "2.0", "method", "notifications/initialized"),
                    request(12, "tools/list")))
            .when()
            .post("/mcp")
            .then()
            .statusCode(200)
            .body("size()", is(2))
            .body("[0].result", notNullValue())
            .body("[1].result.tools.size()", is(4));
    }

    @Test
    public final void testUnacceptableAcceptHeaderReturns406() {
        given()
            .contentType(ContentType.JSON)
            .header("Accept", "text/plain")
            .body(request(13, "ping"))
            .when()
            .post("/mcp")
            .then()
            .statusCode(406);
    }

    @Test
    public final void testGetOnMcpReturns405() {
        given()
            .header("Accept", "text/event-stream")
            .when()
            .get("/mcp")
            .then()
            .statusCode(405);
    }

    @Test
    public final void testProtectedResourceMetadataReturns404WhenAuthDisabled() {
        given()
            .when()
            .get("/.well-known/oauth-protected-resource")
            .then()
            .statusCode(404);

        given()
            .when()
            .get("/.well-known/oauth-protected-resource/mcp")
            .then()
            .statusCode(404);
    }
}
