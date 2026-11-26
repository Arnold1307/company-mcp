package de.papplic.ccr.gateway;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Gateway-Ledger (WS-03 T4). Ein Lauf landet in einer begrenzten Warteschlange; ein einziger
 * Schreiber-Thread speichert die Zeilen in Batches, je Mandant eine Transaktion. So belegt jede
 * Anfrage keinen eigenen Datenbankzugriff mehr. Fehler werden protokolliert und erreichen den
 * Aufrufer nicht. Die Warteschlange liegt im Speicher: Stürzt die Instanz, gehen die Läufe der
 * letzten Millisekunden verloren; {@link #stop()} schreibt beim geordneten Herunterfahren den Rest.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerWriter {

    /** Obergrenze der Warteschlange; danach schreibt der Aufrufer selbst, damit nichts verloren geht. */
    static final int MAX_WARTESCHLANGE = 10_000;
    /** Größte Zahl Zeilen je Batch. */
    static final int MAX_BATCH = 200;

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final LlmRunEventBuffer eventBuffer;
    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;

    @Value("${gateway.instance-id:gateway-1}")
    private String instanceId;

    private final BlockingQueue<GatewayLedgerRecord> warteschlange = new ArrayBlockingQueue<>(MAX_WARTESCHLANGE);
    private volatile boolean laeuft;
    private Thread schreiber;

    @PostConstruct
    void start() {
        laeuft = true;
        schreiber = Thread.ofPlatform().name("gateway-ledger-writer").daemon(true).unstarted(this::schleife);
        schreiber.start();
    }

    /** Stoppt den Schreiber und speichert, was noch in der Warteschlange liegt. */
    @PreDestroy
    void stop() {
        laeuft = false;
        if (schreiber != null) {
            schreiber.interrupt();
            try {
                schreiber.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        List<GatewayLedgerRecord> rest = new ArrayList<>();
        warteschlange.drainTo(rest);
        schreibeBatch(rest);
    }

    /**
     * Stellt den Lauf in die Warteschlange. Der Aufruf kehrt sofort zurück. Ist die Warteschlange
     * voll, schreibt der Aufrufer den Lauf selbst.
     */
    public void writeAsync(GatewayLedgerRecord record) {
        if (record == null || record.tenantId() == null) {
            return;
        }
        if (!warteschlange.offer(record)) {
            log.warn("Ledger-Warteschlange voll ({} Einträge), schreibe direkt", MAX_WARTESCHLANGE);
            schreibeBatch(List.of(record));
        }
    }

    private void schleife() {
        while (laeuft) {
            try {
                GatewayLedgerRecord erster = warteschlange.poll(50, TimeUnit.MILLISECONDS);
                if (erster == null) {
                    continue;
                }
                List<GatewayLedgerRecord> batch = new ArrayList<>(MAX_BATCH);
                batch.add(erster);
                warteschlange.drainTo(batch, MAX_BATCH - 1);
                schreibeBatch(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.warn("Ledger-Batch fehlgeschlagen: {}", e.toString());
            }
        }
    }

    /**
     * Schreibt einen Batch: je Mandant eine Transaktion für die Ledger-Zeilen, danach je Lauf das
     * Ereignis {@code llm.run}. Fehler werden protokolliert.
     */
    void schreibeBatch(List<GatewayLedgerRecord> records) {
        if (records.isEmpty()) {
            return;
        }
        List<GatewayLedgerRecord> normalisiert = records.stream().map(this::normalisiere).toList();
        Map<UUID, List<GatewayLedgerRecord>> nachMandant = normalisiert.stream()
                .collect(Collectors.groupingBy(GatewayLedgerRecord::tenantId, LinkedHashMap::new, Collectors.toList()));
        for (Map.Entry<UUID, List<GatewayLedgerRecord>> gruppe : nachMandant.entrySet()) {
            try {
                transactionTemplate.execute(status -> {
                    tenantContext.activate(gruppe.getKey());
                    for (GatewayLedgerRecord zeile : gruppe.getValue()) {
                        insertZeile(zeile);
                    }
                    return null;
                });
            } catch (RuntimeException e) {
                log.warn("Ledger-Zeilen für Mandant {} nicht gespeichert: {}", gruppe.getKey(), e.toString());
            }
        }
        for (GatewayLedgerRecord zeile : normalisiert) {
            LlmRunEvent event = LlmRunEvent.fromLedger(zeile, instanceId);
            persistEvent(zeile.tenantId(), event);
            eventBuffer.offer(event);
        }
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
        GatewayLedgerRecord normalisiert = normalisiere(record);
        transactionTemplate.execute(status -> {
            tenantContext.activate(normalisiert.tenantId());
            insertZeile(normalisiert);
            return null;
        });
        return normalisiert;
    }

    /** Ergänzt Lauf-ID, Laufreferenz, Zeitpunkt und Kosten, falls sie fehlen. */
    private GatewayLedgerRecord normalisiere(GatewayLedgerRecord record) {
        UUID runId = record.runId() != null ? record.runId() : UUID.randomUUID();
        String laufRef = record.laufRef() != null ? record.laufRef() : runId.toString();
        Instant createdAt = record.createdAt() != null ? record.createdAt() : Instant.now();
        BigDecimal cost = record.costEur() != null ? record.costEur() : BigDecimal.ZERO.setScale(4);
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

    /** Eine Ledger-Zeile in der laufenden Transaktion; der Mandant ist bereits aktiviert. */
    private void insertZeile(GatewayLedgerRecord z) {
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
                .setParameter("id", z.runId())
                .setParameter("tenantId", z.tenantId())
                .setParameter("userId", CatalogSyncService.SYSTEM_USER_ID)
                .setParameter("laufRef", truncate(z.laufRef(), 80))
                .setParameter("costEur", z.costEur())
                .setParameter("modelId", z.modelId())
                .setParameter("classification", z.dataClassification())
                .setParameter("alias", z.alias())
                .setParameter("traceId", z.traceId())
                .setParameter("specRef", truncate(z.specRef(), 256))
                .setParameter("taskRef", truncate(z.taskRef(), 256))
                .setParameter("promptSha", z.promptSha256())
                .setParameter("fallback", z.fallbackUsed())
                .setParameter("promptTokens", z.promptTokens())
                .setParameter("completionTokens", z.completionTokens())
                .setParameter("durationMs", z.durationMs())
                .setParameter("status", z.status())
                .setParameter("sourceSystem", truncate(z.sourceSystem(), 120))
                .setParameter("createdAt", Timestamp.from(z.createdAt()))
                .executeUpdate();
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
