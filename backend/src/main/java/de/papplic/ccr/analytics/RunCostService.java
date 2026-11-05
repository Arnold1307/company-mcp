package de.papplic.ccr.analytics;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Gemeldete Kosten und Lauf-Protokoll je Ticket oder Agentenlauf. Es wird kein Modell
 * aufgerufen und kein Prompt gespeichert. Ein Lauf kann auf eine Skill-Version (SHA-256)
 * und ein Modell verweisen. Ein Modell wird nur gespeichert, wenn das Modell-Register es
 * für die angegebene Datenklasse freigibt. Die Abfragen laufen unter der RLS-Grenze.
 */
@Service
@RequiredArgsConstructor
public class RunCostService {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ModelRegistryService modelRegistryService;

    /** Speichert eine Kostenmeldung ohne Lineage. */
    public RunCost record(UUID tenantId, UUID userId, String laufRef, BigDecimal costEur) {
        return record(tenantId, userId, laufRef, costEur, null, null, null);
    }

    /**
     * Speichert einen Lauf. {@code eventCount} der Rückgabe ist immer 1.
     *
     * @throws IllegalArgumentException bei ungültigen Werten oder wenn das Modell für die
     *                                  Datenklasse nicht freigegeben ist
     */
    public RunCost record(UUID tenantId, UUID userId, String laufRef, BigDecimal costEur,
                          String skillHash, String modelId, String dataClassification) {
        if (tenantId == null || userId == null) {
            throw new IllegalArgumentException("tenantId and userId are required");
        }
        String ref = RunCostRules.laufRef(laufRef);
        BigDecimal cost = RunCostRules.cost(costEur);
        String hash = RunCostRules.skillHash(skillHash);
        String model = RunCostRules.modelId(modelId);
        DataClassification classification = RunCostRules.classification(model, dataClassification);

        if (model != null) {
            ModelComplianceResult compliance = modelRegistryService.checkCompliance(tenantId, model, classification);
            if (!compliance.approved()) {
                throw new IllegalArgumentException(compliance.message());
            }
        }

        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_run_cost
                                (tenant_id, user_id, lauf_ref, cost_eur, skill_hash, model_id, data_classification)
                            VALUES (:tenantId, :userId, :laufRef, :costEur, :skillHash, :modelId, :classification)
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("userId", userId)
                    .setParameter("laufRef", ref)
                    .setParameter("costEur", cost)
                    .setParameter("skillHash", hash)
                    .setParameter("modelId", model)
                    .setParameter("classification", classification == null ? null : classification.name())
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

    /**
     * Einzelne Läufe im Datumsfenster, neueste zuerst, höchstens {@link #LEDGER_LIMIT}.
     * Zeigt Skill-Version, Modell und Datenklasse je Lauf.
     */
    public static final int LEDGER_LIMIT = 500;

    public List<RunLedgerEntry> ledger(UUID tenantId, LocalDate from, LocalDate to) {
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
                    SELECT lauf_ref, skill_hash, model_id, data_classification, cost_eur, created_at
                    FROM tpr_run_cost
                    WHERE created_at >= :fromTs
                      AND created_at <  :toTs
                    ORDER BY created_at DESC
                    LIMIT :limit
                    """)
                    .setParameter("fromTs", startOfDay(range[0]))
                    .setParameter("toTs", endExclusive(range[1]))
                    .setParameter("limit", LEDGER_LIMIT)
                    .getResultList();

            List<RunLedgerEntry> result = new ArrayList<>(rows.size());
            for (Object[] row : rows) {
                result.add(new RunLedgerEntry(
                        (String) row[0],
                        (String) row[1],
                        (String) row[2],
                        (String) row[3],
                        money(row[4]),
                        instant(row[5])));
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

    private Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException("Unexpected timestamp type from tpr_run_cost: " + value);
    }
}
