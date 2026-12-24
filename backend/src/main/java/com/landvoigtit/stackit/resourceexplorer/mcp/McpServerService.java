package com.landvoigtit.stackit.resourceexplorer.mcp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.Set;

/**
 * MCP protocol handler: dispatches JSON-RPC 2.0 requests to the tool and prompt (skill)
 * services and builds the JSON-RPC response envelopes.
 */
@ApplicationScoped
@Slf4j
public class McpServerService {

    public static final String PROTOCOL_VERSION = "2025-06-18";
    public static final int INVALID_REQUEST = -32600;
    public static final int METHOD_NOT_FOUND = -32601;
    public static final int INVALID_PARAMS = -32602;
    public static final int INTERNAL_ERROR = -32603;

    private static final Set<String> SUPPORTED_PROTOCOL_VERSIONS = Set.of("2024-11-05", "2025-03-26", "2025-06-18");

    private final ObjectMapper objectMapper;
    private final McpToolService toolService;
    private final McpPromptService promptService;
    private final String serverName;
    private final String serverVersion;

    @Inject
    public McpServerService(
            final ObjectMapper objectMapper,
            final McpToolService toolService,
            final McpPromptService promptService,
            @ConfigProperty(name = "quarkus.application.name", defaultValue = "resourceexplorer") final String serverName,
            @ConfigProperty(name = "quarkus.application.version", defaultValue = "1.0.0") final String serverVersion) {
        this.objectMapper = objectMapper;
        this.toolService = toolService;
        this.promptService = promptService;
        this.serverName = serverName;
        this.serverVersion = serverVersion;
    }

    /**
     * Handles a single JSON-RPC 2.0 message. Returns {@code null} for notifications,
     * which must not produce a response.
     */
    public final ObjectNode handleRequest(final ObjectNode request) {
        final JsonNode id = request.get("id");
        final JsonNode methodNode = request.get("method");
        if (!isValidRequest(request, methodNode)) {
            return error(id, INVALID_REQUEST, "Invalid JSON-RPC 2.0 request");
        }
        final String method = methodNode.asText();
        if (method.startsWith("notifications/")) {
            return null;
        }
        try {
            return result(id, dispatch(method, request.get("params")));
        } catch (final McpException e) {
            return error(id, e.getCode(), e.getMessage());
        } catch (final Exception e) {
            log.error("Internal error while handling MCP method {}", method, e);
            return error(id, INTERNAL_ERROR, "Internal error");
        }
    }

    private static boolean isValidRequest(final ObjectNode request, final JsonNode methodNode) {
        return request.hasNonNull("jsonrpc")
                && "2.0".equals(request.get("jsonrpc").asText())
                && methodNode != null
                && methodNode.isTextual();
    }

    private JsonNode dispatch(final String method, final JsonNode params) {
        return switch (method) {
            case "initialize" -> initialize(params);
            case "ping" -> objectMapper.createObjectNode();
            case "tools/list" -> toolService.listToolsResult();
            case "tools/call" -> toolService.callToolResult(params);
            case "prompts/list" -> promptService.listPromptsResult();
            case "prompts/get" -> promptService.getPromptResult(params);
            default -> throw new McpException(METHOD_NOT_FOUND, "Method not found: " + method);
        };
    }

    private ObjectNode initialize(final JsonNode params) {
        final String requested = params != null && params.hasNonNull("protocolVersion")
                ? params.get("protocolVersion").asText()
                : null;
        final String negotiated = requested != null && SUPPORTED_PROTOCOL_VERSIONS.contains(requested)
                ? requested
                : PROTOCOL_VERSION;
        final ObjectNode result = objectMapper.createObjectNode();
        result.put("protocolVersion", negotiated);
        final ObjectNode capabilities = result.putObject("capabilities");
        capabilities.putObject("tools").put("listChanged", false);
        capabilities.putObject("prompts").put("listChanged", false);
        final ObjectNode serverInfo = result.putObject("serverInfo");
        serverInfo.put("name", serverName);
        serverInfo.put("version", serverVersion);
        result.put("instructions",
                "Read-only MCP tools and skills to query STACKIT resource data stored in the explorer database. "
                        + "The /mcp endpoint requires the same authentication as the /resources REST API.");
        return result;
    }

    private ObjectNode result(final JsonNode id, final JsonNode resultNode) {
        final ObjectNode response = objectMapper.createObjectNode();
        response.put("jsonrpc", "2.0");
        response.set("id", id == null ? NullNode.getInstance() : id);
        response.set("result", resultNode);
        return response;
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
