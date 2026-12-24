package com.landvoigtit.stackit.resourceexplorer.mcp;

import com.landvoigtit.stackit.resourceexplorer.AggregationItemDto;
import com.landvoigtit.stackit.resourceexplorer.ResourceSearchResultDto;
import com.landvoigtit.stackit.resourceexplorer.StackitResourceDto;
import com.landvoigtit.stackit.resourceexplorer.StackitResourceService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class McpServerServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final StackitResourceService resourceService = mock(StackitResourceService.class);
    private final McpToolService toolService = new McpToolService(objectMapper, resourceService);
    private final McpPromptService promptService = new McpPromptService(objectMapper);
    private final McpServerService serverService =
            new McpServerService(objectMapper, toolService, promptService, "resourceexplorer", "1.0.0");

    private ObjectNode request(final Object id, final String method, final JsonNode params) {
        final ObjectNode node = objectMapper.createObjectNode();
        node.put("jsonrpc", "2.0");
        if (id instanceof String s) {
            node.put("id", s);
        } else {
            node.put("id", (Integer) id);
        }
        node.put("method", method);
        if (params != null) {
            node.set("params", params);
        }
        return node;
    }

    @Test
    public void testInitializeEchoesSupportedProtocolVersion() {
        final ObjectNode params = objectMapper.createObjectNode();
        params.put("protocolVersion", "2025-03-26");
        final ObjectNode response = serverService.handleRequest(request(1, "initialize", params));
        assertEquals("2.0", response.get("jsonrpc").asText());
        assertEquals(1, response.get("id").asInt());
        assertEquals("2025-03-26", response.get("result").get("protocolVersion").asText());
        assertEquals("resourceexplorer", response.get("result").get("serverInfo").get("name").asText());
        assertTrue(response.get("result").get("capabilities").has("tools"));
        assertTrue(response.get("result").get("capabilities").has("prompts"));
    }

    @Test
    public void testInitializeFallsBackForUnsupportedVersion() {
        final ObjectNode params = objectMapper.createObjectNode();
        params.put("protocolVersion", "1999-01-01");
        final ObjectNode response = serverService.handleRequest(request(2, "initialize", params));
        assertEquals(McpServerService.PROTOCOL_VERSION, response.get("result").get("protocolVersion").asText());
    }

    @Test
    public void testToolsListContainsAllTools() {
        final ObjectNode response = serverService.handleRequest(request(3, "tools/list", null));
        final JsonNode tools = response.get("result").get("tools");
        assertEquals(4, tools.size());
        final List<String> names = new java.util.ArrayList<>();
        tools.forEach(t -> names.add(t.get("name").asText()));
        assertTrue(names.containsAll(List.of(
                McpToolService.TOOL_SEARCH_RESOURCES, McpToolService.TOOL_GET_RESOURCE,
                McpToolService.TOOL_BILLING_SUMMARY, McpToolService.TOOL_ACCESS_ISSUES)));
    }

    @Test
    public void testToolsCallSearchResourcesDelegatesToService() {
        final StackitResourceDto dto = new StackitResourceDto();
        dto.setId("uuid-1");
        dto.setName("vm-1");
        final ResourceSearchResultDto searchResult = new ResourceSearchResultDto(
                List.of(dto), 1L, List.of(new AggregationItemDto("VMs", 1L)),
                List.of(), List.of(), List.of());
        when(resourceService.searchResources("vm")).thenReturn(searchResult);

        final ObjectNode params = objectMapper.createObjectNode();
        params.put("name", McpToolService.TOOL_SEARCH_RESOURCES);
        final ObjectNode arguments = params.putObject("arguments");
        arguments.put("q", "vm");

        final ObjectNode response = serverService.handleRequest(request(4, "tools/call", params));
        final JsonNode result = response.get("result");
        assertFalse(result.get("isError").asBoolean());
        assertEquals(1L, result.get("structuredContent").get("totalCount").asLong());
        assertEquals("vm-1", result.get("structuredContent").get("resources").get(0).get("name").asText());
        assertTrue(result.get("content").get(0).get("text").asText().contains("vm-1"));
        verify(resourceService).searchResources("vm");
    }

    @Test
    public void testToolsCallUnknownToolReturnsInvalidParams() {
        final ObjectNode params = objectMapper.createObjectNode();
        params.put("name", "nope");
        final ObjectNode response = serverService.handleRequest(request(5, "tools/call", params));
        assertEquals(McpServerService.INVALID_PARAMS, response.get("error").get("code").asInt());
    }

    @Test
    public void testToolsCallMissingNameReturnsInvalidParams() {
        final ObjectNode response = serverService.handleRequest(request(6, "tools/call", objectMapper.createObjectNode()));
        assertEquals(McpServerService.INVALID_PARAMS, response.get("error").get("code").asInt());
    }

    @Test
    public void testToolsCallGetResourceNotFoundIsToolError() {
        when(resourceService.findById("missing")).thenReturn(null);
        final ObjectNode params = objectMapper.createObjectNode();
        params.put("name", McpToolService.TOOL_GET_RESOURCE);
        final ObjectNode arguments = params.putObject("arguments");
        arguments.put("id", "missing");
        final ObjectNode response = serverService.handleRequest(request(7, "tools/call", params));
        assertTrue(response.get("result").get("isError").asBoolean());
        assertTrue(response.get("result").get("content").get(0).get("text").asText().contains("not found"));
    }

    @Test
    public void testPromptsGetReturnsSkillMessage() {
        final ObjectNode params = objectMapper.createObjectNode();
        params.put("name", McpPromptService.SKILL_BILLING_REPORT);
        final ObjectNode response = serverService.handleRequest(request(8, "prompts/get", params));
        final JsonNode message = response.get("result").get("messages").get(0);
        assertEquals("user", message.get("role").asText());
        assertTrue(message.get("content").get("text").asText().contains(McpToolService.TOOL_BILLING_SUMMARY));
    }

    @Test
    public void testUnknownMethodReturnsMethodNotFound() {
        final ObjectNode response = serverService.handleRequest(request(9, "bogus/method", null));
        assertEquals(McpServerService.METHOD_NOT_FOUND, response.get("error").get("code").asInt());
    }

    @Test
    public void testNotificationReturnsNull() {
        assertNull(serverService.handleRequest(request(null, "notifications/initialized", null)));
    }

    @Test
    public void testInvalidRequestReturnsInvalidRequestError() {
        final ObjectNode invalid = objectMapper.createObjectNode();
        invalid.put("id", 10);
        final ObjectNode response = serverService.handleRequest(invalid);
        assertEquals(McpServerService.INVALID_REQUEST, response.get("error").get("code").asInt());
    }

    @Test
    public void testPingReturnsEmptyResult() {
        final ObjectNode response = serverService.handleRequest(request(11, "ping", null));
        assertNotNull(response.get("result"));
        assertTrue(response.get("result").isEmpty());
    }
}
