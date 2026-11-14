package de.papplic.ccr.metrics;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Reads only one configured tenant under the same tenant RLS context used by application queries. */
@Repository
@RequiredArgsConstructor
public class ReviewEventMetricsRepository {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    public ReviewEventCounts countSince(UUID tenantId, Instant since) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            Object[] row = (Object[]) entityManager.createNativeQuery("""
                            SELECT
                              count(*) FILTER (WHERE event_type = 'review.started') AS started,
                              count(*) FILTER (WHERE event_type = 'review.completed') AS completed,
                              count(*) FILTER (WHERE event_type = 'review.failed') AS failed
                            FROM sdlc_event
                            WHERE tenant_id = :tenantId
                              AND source_system = 'pruefstand'
                              AND event_type IN ('review.started', 'review.completed', 'review.failed')
                              AND occurred_at >= :since
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
                    .getSingleResult();
            return new ReviewEventCounts(((Number) row[0]).longValue(),
                    ((Number) row[1]).longValue(), ((Number) row[2]).longValue());
        });
    }
}
