package de.papplic.ccr.search;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Detects whether the pgvector backend is actually available on the connected
 * database.
 *
 * <p>V7 provisions {@code tpr_item_version.embedding} only when the {@code vector}
 * extension could be created. Every vector-dependent code path consults this
 * component first and degrades to full-text search when it reports {@code false},
 * so the platform runs unchanged on a PostgreSQL instance without pgvector.
 *
 * <p>The probe result is cached for the lifetime of the application context --
 * extensions are not installed or removed at runtime.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class VectorSupport {

    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;

    private volatile Boolean available;

    public boolean isAvailable() {
        Boolean cached = available;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (available == null) {
                available = probe();
                log.info("pgvector availability: {}", available ? "enabled" : "disabled (full-text search only)");
            }
            return available;
        }
    }

    private boolean probe() {
        try {
            Boolean result = transactionTemplate.execute(status -> (Boolean) entityManager
                    .createNativeQuery("""
                            SELECT EXISTS (
                                SELECT 1 FROM information_schema.columns
                                WHERE table_name = 'tpr_item_version'
                                  AND column_name = 'embedding'
                            )
                            """)
                    .getSingleResult());
            return Boolean.TRUE.equals(result);
        } catch (RuntimeException e) {
            log.warn("Could not determine pgvector availability, assuming disabled: {}", e.getMessage());
            return false;
        }
    }
}
