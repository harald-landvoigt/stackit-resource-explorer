package com.landvoigtit.stackit.resourceexplorer.mcp;

/**
 * Tool-level execution failure. Mapped to an MCP tool result with {@code isError: true}
 * instead of a JSON-RPC protocol error, per the MCP specification.
 */
public class McpToolException extends RuntimeException {

    public McpToolException(final String message) {
        super(message);
    }
}
