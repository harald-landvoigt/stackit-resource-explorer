package com.landvoigtit.stackit.resourceexplorer.mcp;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

/**
 * MCP prompts exposed as reusable agent skills. Each skill is a prompt template that
 * instructs an MCP client which tool to call against the resource database and how to
 * present the result.
 */
@ApplicationScoped
public class McpPromptService {

    public static final String SKILL_RESOURCE_OVERVIEW = "resource-overview";
    public static final String SKILL_BILLING_REPORT = "billing-report";
    public static final String SKILL_ACCESS_ISSUES_REPORT = "access-issues-report";

    private final ObjectMapper objectMapper;

    @Inject
    public McpPromptService(final ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public final ObjectNode listPromptsResult() {
        final ObjectNode result = objectMapper.createObjectNode();
        final ArrayNode prompts = result.putArray("prompts");
        prompts.add(prompt(SKILL_RESOURCE_OVERVIEW, "Resource Overview",
                "Skill: build an overview of discovered STACKIT resources (counts by type, region, status and project, "
                        + "plus notable items) using the search_resources tool.",
                true));
        prompts.add(prompt(SKILL_BILLING_REPORT, "Billing Report",
                "Skill: summarize current STACKIT spending per project and organization using the get_billing_summary tool.",
                false));
        prompts.add(prompt(SKILL_ACCESS_ISSUES_REPORT, "Access Issues Report",
                "Skill: report projects with access issues and their severity using the get_access_issues tool.",
                false));
        return result;
    }

    public final ObjectNode getPromptResult(final JsonNode params) {
        if (params == null || !params.hasNonNull("name") || !params.get("name").isTextual()) {
            throw new McpException(McpServerService.INVALID_PARAMS, "prompts/get requires a string 'name' parameter");
        }
        final String name = params.get("name").asText();
        final String query = params != null && params.hasNonNull("arguments") && params.get("arguments").hasNonNull("query")
                ? params.get("arguments").get("query").asText("")
                : "";
        final String text = switch (name) {
            case SKILL_RESOURCE_OVERVIEW -> "Call the MCP tool `" + McpToolService.TOOL_SEARCH_RESOURCES
                    + "` with arguments " + toolArguments("q", query)
                    + " and summarize the returned resources and aggregations (type, region, status, project) for the user.";
            case SKILL_BILLING_REPORT -> "Call the MCP tool `" + McpToolService.TOOL_BILLING_SUMMARY
                    + "` with empty arguments and summarize the returned billing summary (amounts per project/organization and currency) for the user.";
            case SKILL_ACCESS_ISSUES_REPORT -> "Call the MCP tool `" + McpToolService.TOOL_ACCESS_ISSUES
                    + "` with empty arguments and summarize the returned access-issues report (totals, affected projects, detailed issues) for the user.";
            default -> throw new McpException(McpServerService.INVALID_PARAMS, "Unknown prompt: " + name);
        };
        final ObjectNode result = objectMapper.createObjectNode();
        result.put("description", "Skill prompt " + name);
        final ArrayNode messages = result.putArray("messages");
        final ObjectNode message = messages.addObject();
        message.put("role", "user");
        final ObjectNode content = message.putObject("content");
        content.put("type", "text");
        content.put("text", text);
        return result;
    }

    private String toolArguments(final String key, final String value) {
        final ObjectNode args = objectMapper.createObjectNode();
        args.put(key, value);
        return args.toString();
    }

    private ObjectNode prompt(final String name, final String title, final String description, final boolean withQueryArg) {
        final ObjectNode prompt = objectMapper.createObjectNode();
        prompt.put("name", name);
        prompt.put("title", title);
        prompt.put("description", description);
        if (withQueryArg) {
            final ArrayNode arguments = prompt.putArray("arguments");
            final ObjectNode query = arguments.addObject();
            query.put("name", "query");
            query.put("description", "Optional full-text search query to focus the overview.");
            query.put("required", false);
        }
        return prompt;
    }
}
