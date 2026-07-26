package de.papplic.ccr.analytics;

/**
 * Tenant-wide roll-up counters for the dashboard header.
 *
 * <p>Every counter is produced by a single RLS-filtered aggregate query, so the
 * numbers are always scoped to the caller's tenant.
 *
 * @param totalItems          rows in {@code tpr_item}
 * @param totalVersions       rows in {@code tpr_item_version} (all lifecycles)
 * @param totalUsers          rows in {@code app_user}
 * @param totalEvents         rows in {@code tpr_usage}
 * @param activeSubscriptions rows in {@code subscription} with {@code opted_in = true}
 */
public record TotalStats(long totalItems,
                         long totalVersions,
                         long totalUsers,
                         long totalEvents,
                         long activeSubscriptions) {
}
