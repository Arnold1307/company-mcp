package de.papplic.ccr.gateway;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Async gateway run-ledger writer (WS-03 T4). Fire-and-forget on a virtual thread;
 * failures are logged and never reach the chat caller.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerWriter {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final LlmRunEventBuffer eventBuffer;
    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;

    @Value("${gateway.instance-id:gateway-1}")
    private String instanceId;

    /**
     * Persist a successful or failed gateway call and emit {@code llm.run}.
     * Safe to call from the request thread; work runs asynchronously.
     */
    public void writeAsync(GatewayLedgerRecord record) {
        if (record == null || record.tenantId() == null) {
            return;
        }
        Thread.startVirtualThread(() -> {
            try {
                recordAndPublish(record);
            } catch (RuntimeException e) {
                log.warn("Failed to write gateway ledger for alias {} tenant {}: {}",
                        record.alias(), record.tenantId(), e.toString());
            }
        });
    }

    /** Persists the ledger row, submits {@code llm.run} to the event store, and buffers it locally. */
    LlmRunEvent recordAndPublish(GatewayLedgerRecord record) {
        GatewayLedgerRecord stored = writeSync(record);
        LlmRunEvent event = LlmRunEvent.fromLedger(stored, instanceId);
        persistEvent(stored.tenantId(), event);
        eventBuffer.offer(event);
        return event;
    }

    private void persistEvent(UUID tenantId, LlmRunEvent event) {
        try {
            Receipt receipt = eventStoreService.submit(tenantId, objectMapper.valueToTree(event.asEnvelope()));
            if (receipt.status() == ReceiptStatus.REJECTED) {
                log.warn("llm.run event {} rejected by event store for tenant {}: {}",
                        event.eventId(), tenantId, receipt.reason());
            }
        } catch (RuntimeException e) {
            log.warn("Failed to persist llm.run event {} for tenant {}: {}",
                    event.eventId(), tenantId, e.toString());
        }
    }

    /** Synchronous write for tests that need the row immediately. */
    public GatewayLedgerRecord writeSync(GatewayLedgerRecord record) {
        UUID runId = record.runId() != null ? record.runId() : UUID.randomUUID();
        String laufRef = record.laufRef() != null ? record.laufRef() : runId.toString();
        Instant createdAt = record.createdAt() != null ? record.createdAt() : Instant.now();
        BigDecimal cost = record.costEur() != null ? record.costEur() : BigDecimal.ZERO.setScale(4);

        transactionTemplate.execute(status -> {
            tenantContext.activate(record.tenantId());
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_run_cost
                                (id, tenant_id, user_id, lauf_ref, cost_eur, skill_hash, model_id, data_classification,
                                 alias, trace_id, spec_ref, task_ref, prompt_sha256, fallback_used,
                                 prompt_tokens, completion_tokens, duration_ms, status, source_system, created_at)
                            VALUES
                                (:id, :tenantId, :userId, :laufRef, :costEur, NULL, :modelId, :classification,
                                 :alias, :traceId, :specRef, :taskRef, :promptSha, :fallback,
                                 :promptTokens, :completionTokens, :durationMs, :status, :sourceSystem, :createdAt)
                            """)
                    .setParameter("id", runId)
                    .setParameter("tenantId", record.tenantId())
                    .setParameter("userId", CatalogSyncService.SYSTEM_USER_ID)
                    .setParameter("laufRef", truncate(laufRef, 80))
                    .setParameter("costEur", cost)
                    .setParameter("modelId", record.modelId())
                    .setParameter("classification", record.dataClassification())
                    .setParameter("alias", record.alias())
                    .setParameter("traceId", record.traceId())
                    .setParameter("specRef", truncate(record.specRef(), 256))
                    .setParameter("taskRef", truncate(record.taskRef(), 256))
                    .setParameter("promptSha", record.promptSha256())
                    .setParameter("fallback", record.fallbackUsed())
                    .setParameter("promptTokens", record.promptTokens())
                    .setParameter("completionTokens", record.completionTokens())
                    .setParameter("durationMs", record.durationMs())
                    .setParameter("status", record.status())
                    .setParameter("sourceSystem", truncate(record.sourceSystem(), 120))
                    .setParameter("createdAt", Timestamp.from(createdAt))
                    .executeUpdate();
            return null;
        });

        return new GatewayLedgerRecord(
                runId,
                record.tenantId(),
                laufRef,
                record.sourceSystem(),
                record.alias(),
                record.modelId(),
                record.dataClassification(),
                record.traceId(),
                record.specRef(),
                record.taskRef(),
                record.promptSha256(),
                record.fallbackUsed(),
                record.promptTokens(),
                record.completionTokens(),
                cost,
                record.durationMs(),
                record.status(),
                createdAt);
    }

    /**
     * Recent gateway rows for a tenant (newest first). Used by integration tests.
     */
    public List<GatewayLedgerRecord> findRecent(UUID tenantId, int limit) {
        if (tenantId == null) {
            return List.of();
        }
        int capped = Math.max(1, Math.min(limit, 100));
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT id, tenant_id, lauf_ref, source_system, alias, model_id, data_classification,
                                   trace_id, spec_ref, task_ref, prompt_sha256, fallback_used,
                                   prompt_tokens, completion_tokens, cost_eur, duration_ms, status, created_at
                            FROM tpr_run_cost
                            WHERE alias IS NOT NULL
                            ORDER BY created_at DESC
                            LIMIT :limit
                            """)
                    .setParameter("limit", capped)
                    .getResultList();
            List<GatewayLedgerRecord> result = new ArrayList<>(rows.size());
            for (Object[] row : rows) {
                result.add(mapRow(row));
            }
            return result;
        });
    }

    private static GatewayLedgerRecord mapRow(Object[] row) {
        return new GatewayLedgerRecord(
                (UUID) row[0],
                (UUID) row[1],
                (String) row[2],
                (String) row[3],
                (String) row[4],
                (String) row[5],
                (String) row[6],
                (String) row[7],
                (String) row[8],
                (String) row[9],
                (String) row[10],
                Boolean.TRUE.equals(row[11]),
                row[12] == null ? null : ((Number) row[12]).intValue(),
                row[13] == null ? null : ((Number) row[13]).intValue(),
                row[14] instanceof BigDecimal bd ? bd : new BigDecimal(row[14].toString()),
                row[15] == null ? null : ((Number) row[15]).intValue(),
                (String) row[16],
                instant(row[17]));
    }

    private static Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException("Unexpected timestamp type: " + value);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
