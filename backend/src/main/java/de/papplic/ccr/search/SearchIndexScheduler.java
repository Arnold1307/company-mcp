package de.papplic.ccr.search;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Hourly backfill of missing embeddings.
 *
 * <p>Walks every tenant, activates its RLS context, and asks
 * {@link EmbeddingService} to embed each PUBLISHED version that has no
 * embedding yet. The tenant loop is required because {@code tpr_item_version}
 * is FORCE-RLS protected: without an active tenant context the application
 * role sees zero rows.
 *
 * <p>Runs on a virtual thread ({@code spring.threads.virtual.enabled=true}) and
 * is entirely best-effort -- a failing embedding provider only means the
 * affected versions stay unindexed and are retried on the next pass.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SearchIndexScheduler {

    /** Safety valve so one pass cannot fan out into an unbounded number of API calls. */
    private static final int MAX_VERSIONS_PER_RUN = 500;

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final EmbeddingService embeddingService;
    private final VectorSupport vectorSupport;

    @Value("${search.indexing.enabled:true}")
    private boolean enabled;

    @Scheduled(fixedDelay = 3_600_000L)
    public void scheduledReindex() {
        if (!enabled) {
            log.debug("Search indexing disabled (search.indexing.enabled=false) -- skipping run");
            return;
        }
        reindexPending();
    }

    /**
     * Indexes all PUBLISHED versions that currently have no embedding.
     *
     * @return the number of unindexed versions found (whether or not an
     *         embedding could actually be produced for them)
     */
    public int reindexPending() {
        if (!vectorSupport.isAvailable()) {
            log.info("Reindex skipped: pgvector is not available on this database");
            return 0;
        }

        List<UUID> tenantIds = tenantIds();
        int found = 0;
        int indexed = 0;

        for (UUID tenantId : tenantIds) {
            List<Object[]> pending = pendingVersions(tenantId);
            found += pending.size();
            for (Object[] row : pending) {
                UUID versionId = (UUID) row[0];
                String content = (String) row[1];
                try {
                    Boolean stored = transactionTemplate.execute(status -> {
                        tenantContext.activate(tenantId);
                        return embeddingService.indexVersion(versionId, content);
                    });
                    if (Boolean.TRUE.equals(stored)) {
                        indexed++;
                    }
                } catch (RuntimeException e) {
                    log.warn("Failed to index version {}: {}", versionId, e.toString());
                }
            }
        }

        log.info("Search reindex pass complete: {} tenant(s), {} unindexed version(s) found, {} embedded",
                tenantIds.size(), found, indexed);
        return found;
    }

    @SuppressWarnings("unchecked")
    private List<UUID> tenantIds() {
        return transactionTemplate.execute(status ->
                entityManager.createNativeQuery("SELECT id FROM tenant").getResultList());
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> pendingVersions(UUID tenantId) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return entityManager.createNativeQuery("""
                            SELECT id, content
                            FROM tpr_item_version
                            WHERE embedding IS NULL
                              AND lifecycle = 'PUBLISHED'
                            ORDER BY created_at
                            LIMIT :maxRows
                            """)
                    .setParameter("maxRows", MAX_VERSIONS_PER_RUN)
                    .getResultList();
        });
    }
}
