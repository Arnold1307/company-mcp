package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;

import java.util.UUID;

/**
 * Metadata for one gateway LLM call (WS-03 T4/T5). No prompt/response plaintext.
 */
public record GatewayCallContext(
        UUID tenantId,
        UUID projectId,
        String sourceSystem,
        String alias,
        DataClassification dataClassification,
        String traceId,
        String specRef,
        String taskRef,
        String promptSha256
) {
}
