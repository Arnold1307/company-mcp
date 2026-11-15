package de.papplic.ccr.metrics;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Computes one maximum ratio by visiting only explicitly configured tenants under RLS. */
@Repository
@RequiredArgsConstructor
public class GatewayBudgetMetricsRepository {

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    public BigDecimal maximumUsageRatio(List<UUID> tenantIds, String yearMonth) {
        return transactionTemplate.execute(status -> {
            BigDecimal maximum = null;
            for (UUID tenantId : tenantIds) {
                tenantContext.activate(tenantId);
                Object value = entityManager.createNativeQuery("""
                                SELECT MAX(spent_eur / NULLIF(limit_eur, 0))
                                FROM tpr_llm_budget
                                WHERE tenant_id = :tenantId
                                  AND year_month = :yearMonth
                                  AND limit_eur > 0
                                """)
                        .setParameter("tenantId", tenantId)
                        .setParameter("yearMonth", yearMonth)
                        .getSingleResult();
                if (value instanceof BigDecimal ratio && (maximum == null || ratio.compareTo(maximum) > 0)) {
                    maximum = ratio;
                }
            }
            return maximum;
        });
    }
}
