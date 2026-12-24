package com.landvoigtit.stackit.resourceexplorer.mcp;

/**
 * JSON-RPC 2.0 protocol-level error raised while handling an MCP request.
 * Carries the JSON-RPC error code to be returned to the MCP client.
 */
public class McpException extends RuntimeException {

    private final int code;

    public McpException(final int code, final String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
