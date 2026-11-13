package de.papplic.ccr.metrics;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Liest die DORA-relevanten Ereignisse eines Mandanten aus {@code sdlc_event} (V20).
 *
 * <p>Die Abfrage läuft unter dem RLS-Mandantenkontext und filtert zusätzlich nach {@code tenant_id}.
 */
@Repository
@RequiredArgsConstructor
public class DeliveryEventRepository {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    /**
     * Ereignisse des Mandanten ab {@code since} (inklusive), aufsteigend nach Zeit. Die obere Grenze
     * prüft die Berechnung, weil Deploys nach dem Zeitraum für die Durchlaufzeit gebraucht werden.
     */
    public List<DeliveryEvent> findSince(UUID tenantId, Instant since) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT event_type, occurred_at, spec_ref, spec_version
                            FROM sdlc_event
                            WHERE tenant_id = :tenantId
                              AND event_type IN ('release.deployed', 'release.rolled_back', 'spec.approved')
                              AND occurred_at >= :since
                            ORDER BY occurred_at ASC
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
                    .getResultList();

            return rows.stream()
                    .map(r -> new DeliveryEvent(
                            (String) r[0],
                            toInstant(r[1]),
                            (String) r[2],
                            r[3] == null ? null : ((Number) r[3]).intValue()))
                    .toList();
        });
    }

    private static Instant toInstant(Object value) {
        if (value instanceof OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof Timestamp ts) {
            return ts.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException("occurred_at hat unerwarteten Typ: " + value.getClass());
    }
}
