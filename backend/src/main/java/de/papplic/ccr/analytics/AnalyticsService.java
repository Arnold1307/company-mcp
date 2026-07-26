package de.papplic.ccr.analytics;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Read-only aggregations over the telemetry table ({@code tpr_usage}) that back
 * the admin dashboard.
 *
 * <h2>Tenant isolation</h2>
 * Every method runs inside a transaction that first activates the RLS tenant
 * context via {@link TenantContext}. The SQL therefore carries no
 * {@code tenant_id} predicate of its own — PostgreSQL's {@code FORCE ROW LEVEL
 * SECURITY} policy on {@code tpr_usage}, {@code tpr_item}, {@code app_user},
 * {@code tpr_item_version} and {@code subscription} does the filtering. A caller
 * that passes a foreign tenant id simply sees zero rows.
 *
 * <h2>Query shape</h2>
 * All statistics are computed by aggregate SQL with joins — never by fetching
 * rows and counting in Java — so the endpoint cost is independent of the number
 * of usage events or items (no N+1).
 */
@Service
@RequiredArgsConstructor
public class AnalyticsService {

    /** Range used when the caller supplies no explicit {@code from}/{@code to}. */
    public static final int DEFAULT_RANGE_DAYS = 30;

    private static final int MAX_LIMIT = 100;

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    /**
     * Most-used items in a date range, ranked by event count.
     *
     * @param tenantId tenant whose RLS context is activated
     * @param limit    maximum rows (clamped to 1..100)
     * @param from     inclusive start day; {@code null} defaults to 30 days before {@code to}
     * @param to       inclusive end day; {@code null} defaults to today (UTC)
     */
    public List<ItemUsageStat> getTopItems(UUID tenantId, int limit, LocalDate from, LocalDate to) {
        if (tenantId == null) {
            return List.of();
        }
        LocalDate[] range = normalizeRange(from, to);
        if (range == null) {
            return List.of();
        }
        int effectiveLimit = clampLimit(limit);

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            Query query = entityManager.createNativeQuery("""
                    SELECT u.item_id,
                           i.name,
                           i.type,
                           COUNT(*)                  AS event_count,
                           COUNT(DISTINCT u.user_id) AS unique_users
                    FROM tpr_usage u
                    JOIN tpr_item i ON i.id = u.item_id
                    WHERE u.created_at >= :fromTs
                      AND u.created_at <  :toTs
                    GROUP BY u.item_id, i.name, i.type
                    ORDER BY event_count DESC, i.name ASC
                    LIMIT :maxRows
                    """)
                    .setParameter("fromTs", startOfDay(range[0]))
                    .setParameter("toTs", endExclusive(range[1]))
                    .setParameter("maxRows", effectiveLimit);

            return mapItemStats(query);
        });
    }

    /**
     * Event counts bucketed per UTC calendar day. Days without events are omitted.
     */
    public List<DailyActivity> getDailyActivity(UUID tenantId, LocalDate from, LocalDate to) {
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
                    SELECT CAST((u.created_at AT TIME ZONE 'UTC') AS date) AS day,
                           COUNT(*)                                        AS event_count
                    FROM tpr_usage u
                    WHERE u.created_at >= :fromTs
                      AND u.created_at <  :toTs
                    GROUP BY day
                    ORDER BY day ASC
                    """)
                    .setParameter("fromTs", startOfDay(range[0]))
                    .setParameter("toTs", endExclusive(range[1]))
                    .getResultList();

            List<DailyActivity> result = new ArrayList<>(rows.size());
            for (Object[] row : rows) {
                result.add(new DailyActivity(toLocalDate(row[0]), ((Number) row[1]).longValue()));
            }
            return result;
        });
    }

    /**
     * Per-item usage for one specific user (all time), ranked by event count.
     * Used by the "your activity" panel, so the caller must pass its own user id.
     */
    public List<ItemUsageStat> getUserActivity(UUID tenantId, UUID userId, int limit) {
        if (tenantId == null || userId == null) {
            return List.of();
        }
        int effectiveLimit = clampLimit(limit);

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            Query query = entityManager.createNativeQuery("""
                    SELECT u.item_id,
                           i.name,
                           i.type,
                           COUNT(*)                  AS event_count,
                           COUNT(DISTINCT u.user_id) AS unique_users
                    FROM tpr_usage u
                    JOIN tpr_item i ON i.id = u.item_id
                    WHERE u.user_id = :userId
                    GROUP BY u.item_id, i.name, i.type
                    ORDER BY event_count DESC, i.name ASC
                    LIMIT :maxRows
                    """)
                    .setParameter("userId", userId)
                    .setParameter("maxRows", effectiveLimit);

            return mapItemStats(query);
        });
    }

    /**
     * Tenant-wide roll-up counters, computed in a single aggregate statement.
     */
    public TotalStats getTotalStats(UUID tenantId) {
        if (tenantId == null) {
            return new TotalStats(0, 0, 0, 0, 0);
        }

        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);

            Object[] row = (Object[]) entityManager.createNativeQuery("""
                    SELECT (SELECT COUNT(*) FROM tpr_item),
                           (SELECT COUNT(*) FROM tpr_item_version),
                           (SELECT COUNT(*) FROM app_user),
                           (SELECT COUNT(*) FROM tpr_usage),
                           (SELECT COUNT(*) FROM subscription WHERE opted_in = TRUE)
                    """)
                    .getSingleResult();

            return new TotalStats(
                    ((Number) row[0]).longValue(),
                    ((Number) row[1]).longValue(),
                    ((Number) row[2]).longValue(),
                    ((Number) row[3]).longValue(),
                    ((Number) row[4]).longValue());
        });
    }

    // ---------------------------------------------------------------- helpers

    @SuppressWarnings("unchecked")
    private List<ItemUsageStat> mapItemStats(Query query) {
        List<Object[]> rows = query.getResultList();
        List<ItemUsageStat> stats = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            stats.add(new ItemUsageStat(
                    (UUID) row[0],
                    (String) row[1],
                    (String) row[2],
                    ((Number) row[3]).longValue(),
                    ((Number) row[4]).longValue()));
        }
        return stats;
    }

    /**
     * Fills in the documented defaults (last {@value #DEFAULT_RANGE_DAYS} days) and
     * returns {@code null} for an inverted range, which callers translate to an
     * empty result rather than an error.
     */
    private LocalDate[] normalizeRange(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now(ZoneOffset.UTC);
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS);
        if (start.isAfter(end)) {
            return null;
        }
        return new LocalDate[]{start, end};
    }

    private int clampLimit(int limit) {
        return Math.min(Math.max(limit, 1), MAX_LIMIT);
    }

    private Instant startOfDay(LocalDate day) {
        return day.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    /** The end day is inclusive for the caller, so the SQL bound is the next midnight. */
    private Instant endExclusive(LocalDate day) {
        return day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private LocalDate toLocalDate(Object value) {
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        if (value instanceof LocalDate localDate) {
            return localDate;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().atZone(ZoneOffset.UTC).toLocalDate();
        }
        throw new IllegalStateException("Unexpected date type from tpr_usage aggregate: " + value.getClass());
    }
}
