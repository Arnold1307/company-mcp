package de.papplic.ccr.analytics;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Gemeldete Kosten je Ticket oder Agentenlauf. Es wird kein Modell aufgerufen
 * und kein Prompt gespeichert. Die Abfrage läuft wie die übrige Nutzungsstatistik
 * unter der RLS-Mandantengrenze.
 */
@Service
@RequiredArgsConstructor
public class RunCostService {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    /** Speichert eine Meldung. {@code eventCount} der Rückgabe ist immer 1. */
    public RunCost record(UUID tenantId, UUID userId, String laufRef, BigDecimal costEur) {
        if (tenantId == null || userId == null) {
            throw new IllegalArgumentException("tenantId and userId are required");
        }
        String ref = RunCostRules.laufRef(laufRef);
        BigDecimal cost = RunCostRules.cost(costEur);

        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                    INSERT INTO tpr_run_cost (tenant_id, user_id, lauf_ref, cost_eur)
                    VALUES (:tenantId, :userId, :laufRef, :costEur)
                    """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("userId", userId)
                    .setParameter("laufRef", ref)
                    .setParameter("costEur", cost)
                    .executeUpdate();
            return null;
        });
        return new RunCost(ref, cost, 1);
    }

    /**
     * Summen im Datumsfenster. {@code from}/{@code to} sind inklusive; fehlt ein
     * Wert, gilt dasselbe 30-Tage-Fenster wie bei der übrigen Nutzungsstatistik.
     * Ein umgekehrtes Fenster liefert eine leere Liste.
     */
    public List<RunCost> list(UUID tenantId, LocalDate from, LocalDate to) {
        if (tenantId == null) {
            return List.of();
        }
        LocalDate[] range = normalizeRange(from, to);
        if (range == null) {
            return List.of();
        }

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                    SELECT lauf_ref,
                           COALESCE(SUM(cost_eur), 0) AS cost_eur,
                           COUNT(*)                   AS event_count
                    FROM tpr_run_cost
                    WHERE created_at >= :fromTs
                      AND created_at <  :toTs
                    GROUP BY lauf_ref
                    ORDER BY SUM(cost_eur) DESC, lauf_ref ASC
                    """)
                    .setParameter("fromTs", startOfDay(range[0]))
                    .setParameter("toTs", endExclusive(range[1]))
                    .getResultList();

            List<RunCost> result = new ArrayList<>(rows.size());
            for (Object[] row : rows) {
                result.add(new RunCost(
                        (String) row[0],
                        money(row[1]),
                        ((Number) row[2]).longValue()));
            }
            return result;
        });
    }

    private LocalDate[] normalizeRange(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(ZoneOffset.UTC);
        LocalDate start = from != null ? from : end.minusDays(AnalyticsService.DEFAULT_RANGE_DAYS);
        if (start.isAfter(end)) {
            return null;
        }
        return new LocalDate[]{start, end};
    }

    private Instant startOfDay(LocalDate day) {
        return day.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private Instant endExclusive(LocalDate day) {
        return day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private BigDecimal money(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.setScale(4, RoundingMode.HALF_UP);
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(4, RoundingMode.HALF_UP);
        }
        throw new IllegalStateException("Unexpected cost type from tpr_run_cost: " + value);
    }
}
