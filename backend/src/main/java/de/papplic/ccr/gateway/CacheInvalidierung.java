package de.papplic.ccr.gateway;

import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Hört auf dem PostgreSQL-Kanal {@link #KANAL} und ruft {@code bei} auf, sobald eine Freigabe oder
 * ein Alias geändert wurde. Läuft auf einer eigenen Verbindung in einem Daemon-Thread, damit der
 * Connection-Pool nicht belegt wird. Nach jedem (Wieder-)Verbinden ruft er {@code bei} einmal auf,
 * weil Benachrichtigungen während einer Unterbrechung verloren gehen können.
 */
public final class CacheInvalidierung implements AutoCloseable {

    public static final String KANAL = "gateway_freigaben";

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidierung.class);
    private static final long WARTEZEIT_MS = 1_000;
    private static final long WIEDERVERBINDUNG_MS = 5_000;

    private final String url;
    private final String benutzer;
    private final String passwort;
    private final Runnable bei;
    private volatile boolean laufen;
    private Thread thread;

    public CacheInvalidierung(String url, String benutzer, String passwort, Runnable bei) {
        this.url = url;
        this.benutzer = benutzer;
        this.passwort = passwort;
        this.bei = bei;
    }

    public synchronized void start() {
        if (thread != null) {
            return;
        }
        laufen = true;
        thread = new Thread(this::schleife, "gateway-cache-listen");
        thread.setDaemon(true);
        thread.start();
    }

    private void schleife() {
        while (laufen) {
            try (Connection verbindung = DriverManager.getConnection(url, benutzer, passwort)) {
                try (Statement s = verbindung.createStatement()) {
                    s.execute("LISTEN " + KANAL);
                }
                bei.run();
                PGConnection pg = verbindung.unwrap(PGConnection.class);
                while (laufen) {
                    PGNotification[] eingang = pg.getNotifications((int) WARTEZEIT_MS);
                    if (eingang != null && eingang.length > 0) {
                        bei.run();
                    }
                }
            } catch (SQLException e) {
                if (!laufen) {
                    return;
                }
                log.warn("LISTEN auf {} unterbrochen, neuer Versuch in {} ms: {}", KANAL, WIEDERVERBINDUNG_MS, e.getMessage());
                try {
                    Thread.sleep(WIEDERVERBINDUNG_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        laufen = false;
    }
}
