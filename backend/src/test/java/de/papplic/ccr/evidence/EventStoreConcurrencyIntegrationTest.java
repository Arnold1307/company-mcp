package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Gleichzeitige Einreichungen am Ereignisspeicher (WS-06 T2, Spec A-1).
 *
 * <p>Zwei company-mcp-Instanzen gegen dieselbe Datenbank können dasselbe Ereignis gleichzeitig
 * einreichen, etwa wenn ein Dienst nach einem Timeout erneut sendet. Jeder Thread holt sich eine
 * eigene Verbindung und eigene Transaktion aus dem Pool, wie ein eigener Prozess es täte. Erwartet
 * wird: genau eine Zeile, eine Bestätigung {@code accepted}, alle übrigen {@code duplicate}; bei
 * abweichendem Inhalt {@code rejected} mit {@code EVENT_ID_CONFLICT}. Nichts darf fehlschlagen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EventStoreConcurrencyIntegrationTest extends BaseIntegrationTest {

    private static final int SCHREIBER = 8;
    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private EventStoreService eventStore;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void gleichesEreignisGleichzeitig_eineAccepted_alleAnderenDuplicate_eineZeile() throws Exception {
        String eventId = UUID.randomUUID().toString();

        List<Receipt> receipts = einreichenGleichzeitig(i -> body(eventId, "gleich"));

        assertThat(receipts).allSatisfy(r -> assertThat(r.status()).isNotEqualTo(ReceiptStatus.REJECTED));
        assertThat(anzahl(receipts, ReceiptStatus.ACCEPTED)).isEqualTo(1);
        assertThat(anzahl(receipts, ReceiptStatus.DUPLICATE)).isEqualTo(SCHREIBER - 1);
        assertThat(zeilen(eventId)).isEqualTo(1L);
    }

    @Test
    void gleicheIdMitAbweichendemInhalt_gleichzeitig_genauEineWirdGespeichert() throws Exception {
        String eventId = UUID.randomUUID().toString();

        List<Receipt> receipts = einreichenGleichzeitig(i -> body(eventId, "variante-" + i));

        assertThat(anzahl(receipts, ReceiptStatus.ACCEPTED)).isEqualTo(1);
        assertThat(anzahl(receipts, ReceiptStatus.REJECTED)).isEqualTo(SCHREIBER - 1);
        assertThat(receipts)
                .filteredOn(r -> r.status() == ReceiptStatus.REJECTED)
                .allSatisfy(r -> assertThat(r.reason()).contains(EventStoreService.REASON_EVENT_ID_CONFLICT));
        assertThat(zeilen(eventId)).isEqualTo(1L);
    }

    @Test
    void verschiedeneEreignisseGleichzeitig_alleAccepted_alleGespeichert() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < SCHREIBER; i++) {
            ids.add(UUID.randomUUID().toString());
        }

        List<Receipt> receipts = einreichenGleichzeitig(i -> body(ids.get(i), "eigen-" + i));

        assertThat(anzahl(receipts, ReceiptStatus.ACCEPTED)).isEqualTo(SCHREIBER);
        for (String id : ids) {
            assertThat(zeilen(id)).isEqualTo(1L);
        }
    }

    /**
     * Startet {@link #SCHREIBER} Threads, die gleichzeitig (Barriere) einreichen, und sammelt die
     * Empfangsbestätigungen. Fehler in einem Thread werden als Ausnahme weitergereicht.
     */
    private List<Receipt> einreichenGleichzeitig(IntFunction<String> bodyFuerSchreiber) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(SCHREIBER);
        CyclicBarrier start = new CyclicBarrier(SCHREIBER);
        try {
            List<Future<Receipt>> futures = new ArrayList<>();
            for (int i = 0; i < SCHREIBER; i++) {
                int schreiber = i;
                futures.add(pool.submit(() -> {
                    String body = bodyFuerSchreiber.apply(schreiber);
                    start.await(10, TimeUnit.SECONDS);
                    return eventStore.submit(TestSeeds.TENANT_PAPPLIC, objectMapper.readTree(body));
                }));
            }
            List<Receipt> receipts = new ArrayList<>();
            for (Future<Receipt> f : futures) {
                receipts.add(f.get(60, TimeUnit.SECONDS));
            }
            return receipts;
        } finally {
            pool.shutdownNow();
        }
    }

    private static long anzahl(List<Receipt> receipts, ReceiptStatus status) {
        return receipts.stream().filter(r -> r.status() == status).count();
    }

    private long zeilen(String eventId) {
        Long count = transactionTemplate.execute(status -> {
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                    .setParameter("id", TestSeeds.TENANT_PAPPLIC.toString())
                    .getSingleResult();
            return ((Number) entityManager.createNativeQuery(
                            "SELECT COUNT(*) FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .getSingleResult()).longValue();
        });
        return count == null ? 0L : count;
    }

    private static String body(String eventId, String marker) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "spec.approved",
                  "occurred_at": "2026-11-13T18:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "speclab", "instance": "speclab-test-1" },
                  "spec_ref": {
                    "ref": "SPEC-GP-PASSWD",
                    "version": 1,
                    "checksum": "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085"
                  },
                  "payload": { "approved_by": "freigabe-test", "marker": "%s" }
                }
                """.formatted(eventId, TRACE_ID, marker);
    }
}
