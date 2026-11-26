package de.papplic.ccr.gateway;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Group Commit des Ledgers: Wenn {@link LedgerWriter#schreibe} zurückkehrt, ist die Zeile
 * bereits committet und damit lesbar. Die Anfrage darf also nicht antworten, bevor ihre Kosten
 * gespeichert sind. Dazu gleichzeitige Schreiber, die sich Batches teilen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LedgerDurabilityIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private LedgerWriter ledger;

    private static GatewayLedgerRecord eintrag(UUID tenant, String quelle) {
        return new GatewayLedgerRecord(
                UUID.randomUUID(), tenant, null, quelle, "standard", "gpt-4o", "INTERNAL",
                "4bf92f3577b34da6a3ce929d0e0e4736", null, null, null, false, 10, 5,
                new BigDecimal("0.0010"), 42, "OK", Instant.now());
    }

    /** Schaltet das Warten am gemeinsamen Singleton ein, ohne einen eigenen Kontext zu erzeugen. */
    @BeforeEach
    void wartenAktivieren() {
        ReflectionTestUtils.setField(ledger, "wartenAufCommit", true);
    }

    @AfterEach
    void wartenZuruecksetzen() {
        ReflectionTestUtils.setField(ledger, "wartenAufCommit", false);
    }

    @Test
    void schreibe_mitWartenIstNachDerRueckkehrLesbar() {
        GatewayLedgerRecord zeile = eintrag(TestSeeds.TENANT_PAPPLIC, "durability-einzeln");

        ledger.schreibe(zeile);

        List<GatewayLedgerRecord> gelesen = ledger.findRecent(TestSeeds.TENANT_PAPPLIC, 50);
        assertThat(gelesen).extracting(GatewayLedgerRecord::runId).contains(zeile.runId());
    }

    @Test
    void gleichzeitigeSchreiber_teilenSichBatches_undVerlierenKeineZeile() throws Exception {
        int anzahl = 80;
        List<UUID> ids;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        try {
            List<Future<UUID>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < anzahl; i++) {
                GatewayLedgerRecord zeile = eintrag(TestSeeds.TENANT_PAPPLIC, "durability-parallel");
                Callable<UUID> aufgabe = () -> {
                    ledger.schreibe(zeile);
                    return zeile.runId();
                };
                futures.add(pool.submit(aufgabe));
            }
            ids = new java.util.ArrayList<>();
            for (Future<UUID> f : futures) {
                ids.add(f.get());
            }
        } finally {
            pool.shutdown();
        }

        List<UUID> gelesen = ledger.findRecent(TestSeeds.TENANT_PAPPLIC, 100).stream()
                .map(GatewayLedgerRecord::runId).toList();
        assertThat(gelesen).containsAll(ids);
    }
}
