package de.papplic.ccr.gateway;

import de.papplic.ccr.evidence.EventStoreService;
import de.papplic.ccr.iam.TenantContext;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Euro budget check and spend tracking per tenant × project × month (WS-03 T5 / A-6).
 * No configured row → open (calls allowed). {@code spent >= limit} → {@link BudgetExceededException}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BudgetGuard {

    public static final BigDecimal WARN_RATIO = new BigDecimal("0.80");

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final BudgetEventBuffer eventBuffer;
    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;

    @Value("${gateway.instance-id:gateway-1}")
    private String instanceId;

    /**
     * Blocks the call when a budget row exists and {@code spent_eur >= limit_eur}.
     * Missing {@code projectId} or missing budget row → no-op.
     */
    public void check(UUID tenantId, UUID projectId) {
        if (tenantId == null || projectId == null) {
            return;
        }
        String yearMonth = currentYearMonth();
        Optional<BudgetRow> row = load(tenantId, projectId, yearMonth);
        if (row.isEmpty()) {
            return;
        }
        BudgetRow budget = row.get();
        if (budget.spentEur().compareTo(budget.limitEur()) >= 0) {
            throw new BudgetExceededException(projectId, yearMonth, budget.limitEur(), budget.spentEur());
        }
    }

    /**
     * Adds {@code costEur} to spent after a successful call. Emits {@code budget.warning}
     * when the spend ratio crosses 80 %.
     */
    public void recordSpend(UUID tenantId, UUID projectId, BigDecimal costEur) {
        if (tenantId == null || projectId == null || costEur == null || costEur.signum() <= 0) {
            return;
        }
        String yearMonth = currentYearMonth();
        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            var rows = entityManager.createNativeQuery("""
                            SELECT limit_eur, spent_eur FROM tpr_llm_budget
                            WHERE project_id = :projectId AND year_month = :yearMonth
                            FOR UPDATE
                            """)
                    .setParameter("projectId", projectId)
                    .setParameter("yearMonth", yearMonth)
                    .getResultList();
            if (rows.isEmpty()) {
                return null;
            }
            Object[] raw = (Object[]) rows.getFirst();
            BigDecimal limit = money(raw[0]);
            BigDecimal spentBefore = money(raw[1]);
            BigDecimal spentAfter = spentBefore.add(costEur).setScale(4, RoundingMode.HALF_UP);
            entityManager.createNativeQuery("""
                            UPDATE tpr_llm_budget
                            SET spent_eur = :spent, updated_at = now()
                            WHERE project_id = :projectId AND year_month = :yearMonth
                            """)
                    .setParameter("spent", spentAfter)
                    .setParameter("projectId", projectId)
                    .setParameter("yearMonth", yearMonth)
                    .executeUpdate();

            if (crossesWarn(spentBefore, spentAfter, limit)) {
                Map<String, Object> envelope = warningEnvelope(tenantId, projectId, yearMonth, limit, spentAfter);
                persistWarning(tenantId, envelope);
                eventBuffer.offer(envelope);
            }
            return null;
        });
    }

    /** Upsert for admin/tests. */
    public void upsert(UUID tenantId, UUID projectId, String yearMonth, BigDecimal limitEur, BigDecimal spentEur) {
        if (tenantId == null || projectId == null) {
            throw new IllegalArgumentException("tenantId and projectId are required");
        }
        String ym = yearMonth != null ? yearMonth : currentYearMonth();
        BigDecimal limit = limitEur == null ? BigDecimal.ZERO : limitEur.setScale(4, RoundingMode.HALF_UP);
        BigDecimal spent = spentEur == null ? BigDecimal.ZERO : spentEur.setScale(4, RoundingMode.HALF_UP);
        transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            entityManager.createNativeQuery("""
                            INSERT INTO tpr_llm_budget (tenant_id, project_id, year_month, limit_eur, spent_eur)
                            VALUES (:tenantId, :projectId, :yearMonth, :limitEur, :spentEur)
                            ON CONFLICT (tenant_id, project_id, year_month) DO UPDATE SET
                                limit_eur = EXCLUDED.limit_eur,
                                spent_eur = EXCLUDED.spent_eur,
                                updated_at = now()
                            """)
                    .setParameter("tenantId", tenantId)
                    .setParameter("projectId", projectId)
                    .setParameter("yearMonth", ym)
                    .setParameter("limitEur", limit)
                    .setParameter("spentEur", spent)
                    .executeUpdate();
            return null;
        });
    }

    public Optional<BudgetRow> find(UUID tenantId, UUID projectId, String yearMonth) {
        return load(tenantId, projectId, yearMonth != null ? yearMonth : currentYearMonth());
    }

    public static String currentYearMonth() {
        return YearMonth.now(ZoneOffset.UTC).toString();
    }

    private Optional<BudgetRow> load(UUID tenantId, UUID projectId, String yearMonth) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            @SuppressWarnings("unchecked")
            var rows = entityManager.createNativeQuery("""
                            SELECT limit_eur, spent_eur FROM tpr_llm_budget
                            WHERE project_id = :projectId AND year_month = :yearMonth
                            """)
                    .setParameter("projectId", projectId)
                    .setParameter("yearMonth", yearMonth)
                    .getResultList();
            if (rows.isEmpty()) {
                return Optional.<BudgetRow>empty();
            }
            Object[] raw = (Object[]) rows.getFirst();
            return Optional.of(new BudgetRow(money(raw[0]), money(raw[1])));
        });
    }

    private static boolean crossesWarn(BigDecimal before, BigDecimal after, BigDecimal limit) {
        if (limit.signum() <= 0) {
            return false;
        }
        BigDecimal beforeRatio = before.divide(limit, 8, RoundingMode.HALF_UP);
        BigDecimal afterRatio = after.divide(limit, 8, RoundingMode.HALF_UP);
        return beforeRatio.compareTo(WARN_RATIO) < 0 && afterRatio.compareTo(WARN_RATIO) >= 0;
    }

    private Map<String, Object> warningEnvelope(
            UUID tenantId, UUID projectId, String yearMonth, BigDecimal limit, BigDecimal spent) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenant_id", tenantId.toString());
        payload.put("project_id", projectId.toString());
        payload.put("year_month", yearMonth);
        payload.put("limit_eur", limit.toPlainString());
        payload.put("spent_eur", spent.toPlainString());
        payload.put("ratio", spent.divide(limit, 4, RoundingMode.HALF_UP).toPlainString());

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", UUID.randomUUID().toString());
        envelope.put("event_type", "budget.warning");
        envelope.put("occurred_at", Instant.now().toString());
        envelope.put("trace_id", TraceIds.random());
        envelope.put("source", Map.of("system", "company-mcp", "instance",
                instanceId == null || instanceId.isBlank() ? "gateway" : instanceId));
        envelope.put("payload", payload);
        return envelope;
    }

    private void persistWarning(UUID tenantId, Map<String, Object> envelope) {
        try {
            Receipt receipt = eventStoreService.submit(tenantId, objectMapper.valueToTree(envelope));
            if (receipt.status() == ReceiptStatus.REJECTED) {
                log.warn("budget.warning event {} rejected by event store for tenant {}: {}",
                        envelope.get("event_id"), tenantId, receipt.reason());
            }
        } catch (RuntimeException e) {
            log.warn("Failed to persist budget.warning event {} for tenant {}: {}",
                    envelope.get("event_id"), tenantId, e.toString());
        }
    }

    private static BigDecimal money(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.setScale(4, RoundingMode.HALF_UP);
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(4, RoundingMode.HALF_UP);
        }
        throw new IllegalStateException("Unexpected money type: " + value);
    }

    public record BudgetRow(BigDecimal limitEur, BigDecimal spentEur) {
    }
}
