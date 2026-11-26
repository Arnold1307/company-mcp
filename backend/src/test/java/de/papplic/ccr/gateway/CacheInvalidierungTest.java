package de.papplic.ccr.gateway;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.ModelRegistryService;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prüft den PostgreSQL-LISTEN-Kanal: Ein NOTIFY auf {@link CacheInvalidierung#KANAL} muss den
 * Callback der Instanz auslösen. Das ist der Mechanismus, mit dem Modell- und Alias-Änderungen
 * anderer Instanzen den Cache hier leeren.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CacheInvalidierungTest extends BaseIntegrationTest {

    @Autowired
    private ModelRegistryService models;

    @Value("${spring.datasource.url}")
    private String url;

    @Value("${spring.datasource.username}")
    private String benutzer;

    @Value("${spring.datasource.password}")
    private String passwort;

    @Test
    void notifyLoestCallbackDerInstanzAus() throws Exception {
        AtomicInteger aufrufe = new AtomicInteger();
        try (CacheInvalidierung kanal = new CacheInvalidierung(url, benutzer, passwort, aufrufe::incrementAndGet)) {
            kanal.start();
            // Beim Verbinden ruft der Kanal einmal auf (Benachrichtigungen seit einem Abbruch nachholen)
            warteBis(() -> aufrufe.get() >= 1);
            int vorher = aufrufe.get();

            try (Connection c = DriverManager.getConnection(url, benutzer, passwort);
                 Statement s = c.createStatement()) {
                s.execute("SELECT pg_notify('" + CacheInvalidierung.KANAL + "', 'test')");
            }

            warteBis(() -> aufrufe.get() > vorher);
            assertThat(aufrufe.get()).isGreaterThan(vorher);
        }
    }

    private static void warteBis(BooleanSupplier bedingung) throws InterruptedException {
        long ende = System.currentTimeMillis() + 15_000;
        while (!bedingung.getAsBoolean()) {
            if (System.currentTimeMillis() > ende) {
                throw new AssertionError("Callback wurde nicht innerhalb von 15 s ausgelöst");
            }
            Thread.sleep(50);
        }
    }

    /**
     * Beweist den Weg über Instanzgrenzen: Eine Modellspeicherung muss auf einer fremden,
     * lauschenden Verbindung (= andere Instanz) als NOTIFY mit dem Schlüssel Mandant:Modell ankommen.
     */
    @Test
    void modellSpeichernSendetNotifyAnAndereInstanzen() throws Exception {
        try (Connection lauscher = DriverManager.getConnection(url, benutzer, passwort);
             Statement s = lauscher.createStatement()) {
            s.execute("LISTEN " + CacheInvalidierung.KANAL);

            ApprovedModel gpt = models.findModel(TestSeeds.TENANT_PAPPLIC, "gpt-4o").orElseThrow();
            models.save(TestSeeds.TENANT_PAPPLIC, gpt);

            PGNotification[] eingang = lauscher.unwrap(PGConnection.class).getNotifications(10_000);
            assertThat(eingang).isNotNull();
            assertThat(eingang[eingang.length - 1].getParameter())
                    .isEqualTo(TestSeeds.TENANT_PAPPLIC + ":gpt-4o");
        }
    }
}
