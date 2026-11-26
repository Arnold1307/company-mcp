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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * Gateway-Ledger (WS-03 T4) mit Group Commit.
 *
 * <p>Mehrere Schreiber-Threads bündeln die gleichzeitig eintreffenden Zeilen in Transaktionen je
 * Mandant (Group Commit). Mit {@code gateway.ledger.warten-auf-commit=true} wartet jede Anfrage,
 * bis ihre Zeile committet ist; im Standard kehrt sie sofort zurück, und die Zeile folgt im
 * nächsten Batch. Bei einem Absturz der Anwendung kann im Standard die Warteschlange verloren
 * gehen; {@link #stop()} schreibt beim geordneten Herunterfahren den Rest.
 *
 * <p>Das {@code llm.run}-Ereignis wird danach von einem eigenen Thread in den Ereignisspeicher
 * geschrieben. Es ist asynchron und hält den Batch-Takt nicht auf.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LedgerWriter {

    /** Obergrenze je Warteschlange; danach schreibt der Aufrufer selbst, damit nichts verloren geht. */
    static final int MAX_WARTESCHLANGE = 10_000;
    /** Größte Zahl Zeilen je Transaktion. */
    static final int MAX_BATCH = 200;
    /**
     * Parallele Schreiber im synchronen Modus ({@code warten-auf-commit=true}).
     * Im asynchronen Standardmodus genügt ein einziger Schreiber, damit sich Batches statt
     * konkurrierender Einzel-Transaktionen bündeln und das Latenzziel (< 30 ms) stabil bleibt.
     */
    static final int SCHREIBER_ANZAHL_SYNC = 4;
    /** Wie lange eine Anfrage höchstens auf ihre Kostenzeile wartet. */
    static final long WARTEZEIT_SEKUNDEN = 10;

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final LlmRunEventBuffer eventBuffer;
    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;

    @Value("${gateway.instance-id:gateway-1}")
    private String instanceId;

    /**
     * {@code true}: Die Anfrage wartet, bis ihre Kostenzeile committet ist (Haltbarkeit vor
     * Latenz). {@code false} (Standard): Die Anfrage kehrt sofort zurück; die Zeile folgt im
     * nächsten Batch (ca. 50 ms). Messung WS-03 T9: mit Warten liegt der Median-Aufschlag bei
     * ca. 30–40 ms, ohne Warten bei ca. 20–25 ms.
     */
    @Value("${gateway.ledger.warten-auf-commit:false}")
    private boolean wartenAufCommit;

    /** Paketsichtbar, damit Tests einen Batch gezielt schreiben können. */
    record Eintrag(GatewayLedgerRecord record, CompletableFuture<Void> fertig) {}

    private record Ereignis(UUID tenantId, LlmRunEvent event) {}

    private final BlockingQueue<Eintrag> warteschlange = new ArrayBlockingQueue<>(MAX_WARTESCHLANGE);
    private final BlockingQueue<Ereignis> ereignisse = new ArrayBlockingQueue<>(MAX_WARTESCHLANGE);
    private volatile boolean laeuft;
    private final List<Thread> schreiber = new ArrayList<>();
    private Thread ereignisSchreiber;

    @PostConstruct
    void start() {
        laeuft = true;
        int anzahl = wartenAufCommit ? SCHREIBER_ANZAHL_SYNC : 1;
        for (int i = 0; i < anzahl; i++) {
            Thread t = Thread.ofPlatform().name("gateway-ledger-writer-" + i).daemon(true).unstarted(this::schleife);
            schreiber.add(t);
            t.start();
        }
        ereignisSchreiber = Thread.ofPlatform().name("gateway-event-writer").daemon(true)
                .unstarted(this::ereignisSchleife);
        ereignisSchreiber.start();
    }

    /** Stoppt beide Schreiber und speichert, was noch in den Warteschlangen liegt. */
    @PreDestroy
    void stop() {
        laeuft = false;
        List<Thread> alle = new ArrayList<>(schreiber);
        alle.add(ereignisSchreiber);
        for (Thread t : alle) {
            if (t != null) {
                t.interrupt();
                try {
                    t.join(10_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        List<Eintrag> rest = new ArrayList<>();
        warteschlange.drainTo(rest);
        if (!rest.isEmpty()) {
            schreibeLedger(rest);
        }
        List<Ereignis> restEreignisse = new ArrayList<>();
        ereignisse.drainTo(restEreignisse);
        restEreignisse.forEach(this::speichereEreignis);
    }

    /**
     * Stellt die Kostenzeile in die Warteschlange. Mit {@code gateway.ledger.warten-auf-commit=true}
     * kehrt der Aufruf erst zurück, wenn die Zeile committet ist. Ist die Warteschlange voll,
     * schreibt der Aufrufer selbst. Scheitert der Schreibvorgang, wird das protokolliert; die
     * Anfrage schlägt nicht fehl.
     */
    public void schreibe(GatewayLedgerRecord record) {
        if (record == null || record.tenantId() == null) {
            return;
        }
        CompletableFuture<Void> fertig = new CompletableFuture<>();
        Eintrag eintrag = new Eintrag(record, fertig);
        if (!warteschlange.offer(eintrag)) {
            log.warn("Ledger-Warteschlange voll ({} Einträge), schreibe direkt", MAX_WARTESCHLANGE);
            schreibeLedger(List.of(eintrag));
        }
        if (!wartenAufCommit) {
            return;
        }
        try {
            fertig.get(WARTEZEIT_SEKUNDEN, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            log.warn("Kostenzeile für Mandant {} nach {} s noch nicht gespeichert", record.tenantId(), WARTEZEIT_SEKUNDEN);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            log.warn("Kostenzeile für Mandant {} nicht gespeichert: {}", record.tenantId(), e.getCause());
        }
    }

    private void schleife() {
        List<Eintrag> batch = new ArrayList<>(MAX_BATCH);
        while (laeuft) {
            try {
                Eintrag erster = warteschlange.poll(50, TimeUnit.MILLISECONDS);
                if (erster == null) {
                    continue;
                }
                batch.clear();
                batch.add(erster);
                warteschlange.drainTo(batch, MAX_BATCH - 1);
                schreibeLedger(batch);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.warn("Ledger-Batch fehlgeschlagen: {}", e.toString());
            }
        }
    }

    private void ereignisSchleife() {
        while (laeuft) {
            try {
                Ereignis erstes = ereignisse.poll(50, TimeUnit.MILLISECONDS);
                if (erstes == null) {
                    continue;
                }
                speichereEreignis(erstes);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.warn("Ereignis-Schreiben fehlgeschlagen: {}", e.toString());
            }
        }
    }

    /**
     * Schreibt einen Batch: je Mandant eine Transaktion. Erst nach dem Commit werden die wartenden
     * Anfragen freigegeben und die Ereignisse eingereiht.
     */
    void schreibeLedger(List<Eintrag> batch) {
        if (batch.isEmpty()) {
            return;
        }
        Map<UUID, List<Eintrag>> nachMandant = batch.stream()
                .collect(Collectors.groupingBy(e -> e.record().tenantId(), LinkedHashMap::new, Collectors.toList()));
        for (Map.Entry<UUID, List<Eintrag>> gruppe : nachMandant.entrySet()) {
            List<GatewayLedgerRecord> zeilen = gruppe.getValue().stream()
                    .map(e -> normalisiere(e.record())).toList();
            try {
                transactionTemplate.execute(status -> {
                    tenantContext.activate(gruppe.getKey());
                    // Nur für diese Transaktion: der Commit ist für die Datenbank sofort sichtbar,
                    // ohne auf den WAL-Fsync zu warten. Ein Absturz der Anwendung verliert nichts;
                    // ein Absturz des Datenbankservers kann die letzten Millisekunden kosten.
                    entityManager.createNativeQuery("SET LOCAL synchronous_commit = off").executeUpdate();
                    insertZeilen(zeilen);
                    return null;
                });
                for (int i = 0; i < zeilen.size(); i++) {
                    gruppe.getValue().get(i).fertig().complete(null);
                    // Ein nicht erzeugbares Ereignis betrifft nur diesen Lauf, nicht die übrigen.
                    try {
                        reiheEreignisEin(gruppe.getKey(), zeilen.get(i));
                    } catch (RuntimeException e) {
                        log.warn("llm.run-Ereignis für Lauf {} nicht erzeugt: {}", zeilen.get(i).runId(), e.toString());
                    }
                }
            } catch (RuntimeException e) {
                log.warn("Ledger-Zeilen für Mandant {} nicht gespeichert: {}", gruppe.getKey(), e.toString());
                gruppe.getValue().forEach(eintrag -> eintrag.fertig().complete(null));
            }
        }
    }

    private void reiheEreignisEin(UUID tenantId, GatewayLedgerRecord zeile) {
        Ereignis ereignis = new Ereignis(tenantId, LlmRunEvent.fromLedger(zeile, instanceId));
        if (!ereignisse.offer(ereignis)) {
            speichereEreignis(ereignis);
        }
    }

    private void speichereEreignis(Ereignis ereignis) {
        persistEvent(ereignis.tenantId(), ereignis.event());
        eventBuffer.offer(ereignis.event());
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
            insertZeilen(List.of(normalisiert));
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

    private static final String INSERT_LEDGER = """
            INSERT INTO tpr_run_cost
                (id, tenant_id, user_id, lauf_ref, cost_eur, skill_hash, model_id, data_classification,
                 alias, trace_id, spec_ref, task_ref, prompt_sha256, fallback_used,
                 prompt_tokens, completion_tokens, duration_ms, status, source_system, created_at)
            VALUES (?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    /**
     * Ledger-Zeilen in der laufenden Transaktion als JDBC-Batch: eine Ausführung statt einer
     * Datenbankrunde je Zeile. Der Mandant ist bereits aktiviert.
     */
    private void insertZeilen(List<GatewayLedgerRecord> zeilen) {
        entityManager.unwrap(org.hibernate.Session.class).doWork(verbindung -> {
            try (var ps = verbindung.prepareStatement(INSERT_LEDGER)) {
                for (GatewayLedgerRecord z : zeilen) {
                    ps.setObject(1, z.runId());
                    ps.setObject(2, z.tenantId());
                    ps.setObject(3, CatalogSyncService.SYSTEM_USER_ID);
                    ps.setString(4, truncate(z.laufRef(), 80));
                    ps.setBigDecimal(5, z.costEur());
                    ps.setString(6, z.modelId());
                    ps.setString(7, z.dataClassification());
                    ps.setString(8, z.alias());
                    ps.setString(9, z.traceId());
                    ps.setString(10, truncate(z.specRef(), 256));
                    ps.setString(11, truncate(z.taskRef(), 256));
                    ps.setString(12, z.promptSha256());
                    ps.setBoolean(13, z.fallbackUsed());
                    setNullableInt(ps, 14, z.promptTokens());
                    setNullableInt(ps, 15, z.completionTokens());
                    setNullableInt(ps, 16, z.durationMs());
                    ps.setString(17, z.status());
                    ps.setString(18, truncate(z.sourceSystem(), 120));
                    ps.setTimestamp(19, Timestamp.from(z.createdAt()));
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    private static void setNullableInt(java.sql.PreparedStatement ps, int index, Integer value) throws java.sql.SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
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
