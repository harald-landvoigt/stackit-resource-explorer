package com.landvoigtit.stackit.resourceexplorer.mcp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import com.landvoigtit.stackit.resourceexplorer.ResourceSearchResultDto;
import com.landvoigtit.stackit.resourceexplorer.StackitResourceDto;
import com.landvoigtit.stackit.resourceexplorer.StackitResourceService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;

/**
 * MCP tool catalog and dispatcher. Every tool is a read-only query against resource data
 * stored in the explorer database, backed by {@link StackitResourceService} — the same
 * service used by the {@code /resources} REST endpoint for the UI.
 */
@ApplicationScoped
@Slf4j
public class McpToolService {

    public static final String TOOL_SEARCH_RESOURCES = "search_resources";
    public static final String TOOL_GET_RESOURCE = "get_resource";
    public static final String TOOL_BILLING_SUMMARY = "get_billing_summary";
    public static final String TOOL_ACCESS_ISSUES = "get_access_issues";

    private static final int MAX_QUERY_LENGTH = 256;

    private final ObjectMapper objectMapper;
    private final StackitResourceService resourceService;

    @Inject
    public McpToolService(final ObjectMapper objectMapper, final StackitResourceService resourceService) {
        this.objectMapper = objectMapper;
        this.resourceService = resourceService;
    }

    public final ObjectNode listToolsResult() {
        final ObjectNode result = objectMapper.createObjectNode();
        final ArrayNode tools = result.putArray("tools");
        tools.add(tool(TOOL_SEARCH_RESOURCES,
                "Search STACKIT resources stored in the explorer database via PostgreSQL full-text search. "
                        + "Returns up to 100 matching resources plus aggregations by type, region, status and project.",
                querySchema()));
        tools.add(tool(TOOL_GET_RESOURCE,
                "Get a single stored STACKIT resource by its UUID, including tags and full detail data.",
                idSchema()));
        tools.add(tool(TOOL_BILLING_SUMMARY,
                "Get the billing cost summary per project and organization stored in the database.",
                emptySchema()));
        tools.add(tool(TOOL_ACCESS_ISSUES,
                "Get the consolidated access-issues audit report (summary, project matrix, detailed issues) stored in the database.",
                emptySchema()));
        return result;
    }

    public final ObjectNode callToolResult(final JsonNode params) {
        if (params == null || !params.hasNonNull("name") || !params.get("name").isTextual()) {
            throw new McpException(McpServerService.INVALID_PARAMS, "tools/call requires a string 'name' parameter");
        }
        final String name = params.get("name").asText();
        final JsonNode arguments = params.get("arguments");
        try {
            return successResult(callTool(name, arguments));
        } catch (final McpToolException e) {
            log.debug("MCP tool {} failed: {}", name, e.getMessage());
            return errorResult(e.getMessage());
        }
    }

    private Object callTool(final String name, final JsonNode arguments) {
        return switch (name) {
            case TOOL_SEARCH_RESOURCES -> searchResources(arguments);
            case TOOL_GET_RESOURCE -> getResource(arguments);
            case TOOL_BILLING_SUMMARY -> resourceService.getBillingSummary();
            case TOOL_ACCESS_ISSUES -> resourceService.getAccessIssues();
            default -> throw new McpException(McpServerService.INVALID_PARAMS, "Unknown tool: " + name);
        };
    }

    private ResourceSearchResultDto searchResources(final JsonNode arguments) {
        String query = null;
        if (arguments != null && arguments.hasNonNull("q")) {
            if (!arguments.get("q").isTextual()) {
                throw new McpException(McpServerService.INVALID_PARAMS, "'q' must be a string");
            }
            query = arguments.get("q").asText();
            if (query.length() > MAX_QUERY_LENGTH) {
                throw new McpException(McpServerService.INVALID_PARAMS, "Search query must not exceed 256 characters");
            }
        }
        return resourceService.searchResources(query);
    }

    private StackitResourceDto getResource(final JsonNode arguments) {
        if (arguments == null || !arguments.hasNonNull("id") || !arguments.get("id").isTextual()) {
            throw new McpException(McpServerService.INVALID_PARAMS, "get_resource requires a string 'id' parameter");
        }
        final String id = arguments.get("id").asText();
        final StackitResourceDto dto = resourceService.findById(id);
        if (dto == null) {
            throw new McpToolException("Resource with ID " + id + " not found");
        }
        return dto;
    }

    private ObjectNode successResult(final Object value) {
        final JsonNode structured = objectMapper.valueToTree(value);
        final ObjectNode result = objectMapper.createObjectNode();
        final ArrayNode content = result.putArray("content");
        final ObjectNode text = content.addObject();
        text.put("type", "text");
        text.put("text", structured.toString());
        result.set("structuredContent", structured);
        result.put("isError", false);
        return result;
    }

    private ObjectNode errorResult(final String message) {
        final ObjectNode result = objectMapper.createObjectNode();
        final ArrayNode content = result.putArray("content");
        final ObjectNode text = content.addObject();
        text.put("type", "text");
        text.put("text", message);
        result.put("isError", true);
        return result;
    }

    private ObjectNode tool(final String name, final String description, final ObjectNode inputSchema) {
        final ObjectNode tool = objectMapper.createObjectNode();
        tool.put("name", name);
        tool.put("description", description);
        tool.set("inputSchema", inputSchema);
        return tool;
    }

    private ObjectNode querySchema() {
        final ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        final ObjectNode properties = schema.putObject("properties");
        final ObjectNode q = properties.putObject("q");
        q.put("type", "string");
        q.put("maxLength", MAX_QUERY_LENGTH);
        q.put("description", "Full-text search query (max 256 characters). Omit to list the most recently discovered resources.");
        schema.put("additionalProperties", false);
        return schema;
    }

    private ObjectNode idSchema() {
        final ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        final ObjectNode properties = schema.putObject("properties");
        final ObjectNode id = properties.putObject("id");
        id.put("type", "string");
        id.put("format", "uuid");
        id.put("description", "UUID of the stored resource.");
        final ArrayNode required = schema.putArray("required");
        required.add("id");
        schema.put("additionalProperties", false);
        return schema;
    }

    private ObjectNode emptySchema() {
        final ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        schema.putObject("properties");
        schema.put("additionalProperties", false);
        return schema;
    }
}
