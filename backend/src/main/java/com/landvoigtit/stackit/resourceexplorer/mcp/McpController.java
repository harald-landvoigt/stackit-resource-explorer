package com.landvoigtit.stackit.resourceexplorer.mcp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP (Model Context Protocol) Streamable HTTP endpoint at {@code POST /mcp}.
 * <p>
 * Stateless JSON-RPC 2.0 transport: requests receive an {@code application/json} response,
 * notifications receive {@code 202 Accepted} with no body. Server-initiated SSE streams
 * (GET) are not supported, so GET is answered with {@code 405} by the JAX-RS runtime.
 * <p>
 * When authentication is enabled, {@code /mcp} is protected by
 * {@link com.landvoigtit.stackit.resourceexplorer.auth.AuthRequestFilter} exactly like the
 * {@code /resources/**} REST endpoint used by the UI.
 */
@Path("/mcp")
@Slf4j
public class McpController {

    private final ObjectMapper objectMapper;
    private final McpServerService serverService;

    @Inject
    public McpController(final ObjectMapper objectMapper, final McpServerService serverService) {
        this.objectMapper = objectMapper;
        this.serverService = serverService;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public final Response handle(@HeaderParam("Accept") final String accept, final JsonNode payload) {
        if (!acceptsJson(accept)) {
            return Response.status(Response.Status.NOT_ACCEPTABLE).build();
        }
        if (payload == null || !payload.isObject() && !payload.isArray()) {
            return Response.ok(error(null, McpServerService.INVALID_REQUEST, "Request body must be a JSON-RPC 2.0 message"),
                    MediaType.APPLICATION_JSON).build();
        }
        if (payload.isArray()) {
            return handleBatch(payload);
        }
        final ObjectNode response = serverService.handleRequest((ObjectNode) payload);
        if (response == null) {
            return Response.accepted().build();
        }
        return Response.ok(response, MediaType.APPLICATION_JSON).build();
    }

    private Response handleBatch(final JsonNode payload) {
        final List<ObjectNode> responses = new ArrayList<>();
        for (final JsonNode message : payload) {
            if (!message.isObject()) {
                responses.add(error(null, McpServerService.INVALID_REQUEST, "Batch entries must be JSON-RPC 2.0 message objects"));
                continue;
            }
            final ObjectNode response = serverService.handleRequest((ObjectNode) message);
            if (response != null) {
                responses.add(response);
            }
        }
        if (responses.isEmpty()) {
            return Response.accepted().build();
        }
        final ArrayNode batch = objectMapper.createArrayNode();
        responses.forEach(batch::add);
        return Response.ok(batch, MediaType.APPLICATION_JSON).build();
    }

    private static boolean acceptsJson(final String accept) {
        if (accept == null || accept.isBlank()) {
            return true;
        }
        return accept.contains("application/json")
                || accept.contains("text/event-stream")
                || accept.contains("*/*");
    }

    private ObjectNode error(final JsonNode id, final int code, final String message) {
        final ObjectNode response = objectMapper.createObjectNode();
        response.put("jsonrpc", "2.0");
        response.set("id", id == null ? NullNode.getInstance() : id);
        final ObjectNode error = response.putObject("error");
        error.put("code", code);
        error.put("message", message);
        return response;
    }
}
