package de.papplic.ccr.mcp;

import lombok.extern.slf4j.Slf4j;

import java.util.UUID;

/**
 * Builds the error returned to an MCP client for unexpected failures.
 *
 * <p>The client only sees a generic message plus a correlation id; the full
 * exception (with internal details) goes to the server log under the same id,
 * so operators can match a client report to the stack trace without leaking
 * database or configuration details through the protocol.
 */
@Slf4j
final class McpErrors {

    private McpErrors() {
    }

    static RuntimeException internal(String operation, Exception cause) {
        String ref = UUID.randomUUID().toString();
        log.error("MCP operation '{}' failed (ref={})", operation, ref, cause);
        return new RuntimeException("Internal error in " + operation + " (ref " + ref + ")", cause);
    }
}
