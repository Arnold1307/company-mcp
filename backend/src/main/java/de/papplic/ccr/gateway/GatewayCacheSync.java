package de.papplic.ccr.gateway;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verbindet den Alias-Cache mit allen Instanzen: Jede Änderung an Freigaben oder Aliasen wird über
 * PostgreSQL NOTIFY bekanntgegeben, und jede Instanz leert daraufhin ihren Cache.
 */
@Component
public class GatewayCacheSync {

    private final AliasRegistryService aliases;
    private final String url;
    private final String benutzer;
    private final String passwort;
    private CacheInvalidierung kanal;

    public GatewayCacheSync(AliasRegistryService aliases,
                            @Value("${spring.datasource.url}") String url,
                            @Value("${spring.datasource.username}") String benutzer,
                            @Value("${spring.datasource.password}") String passwort) {
        this.aliases = aliases;
        this.url = url;
        this.benutzer = benutzer;
        this.passwort = passwort;
    }

    @PostConstruct
    void start() {
        if (!url.startsWith("jdbc:postgresql:")) {
            return; // ohne PostgreSQL gibt es keinen LISTEN-Kanal
        }
        kanal = new CacheInvalidierung(url, benutzer, passwort, aliases::leereCache);
        kanal.start();
    }

    @PreDestroy
    void stop() {
        if (kanal != null) {
            kanal.close();
        }
    }
}
