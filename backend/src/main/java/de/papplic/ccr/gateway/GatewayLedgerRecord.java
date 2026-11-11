package de.papplic.ccr.gateway;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Persisted gateway run-ledger row (no prompt/response plaintext).
 */
public record GatewayLedgerRecord(
        UUID runId,
        UUID tenantId,
        String laufRef,
        String sourceSystem,
        String alias,
        String modelId,
        String dataClassification,
        String traceId,
        String specRef,
        String taskRef,
        String promptSha256,
        boolean fallbackUsed,
        Integer promptTokens,
        Integer completionTokens,
        BigDecimal costEur,
        Integer durationMs,
        String status,
        Instant createdAt
) {
}
