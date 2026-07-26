package de.papplic.ccr.analytics;

import java.util.UUID;

/**
 * Aggregated usage for a single catalog item.
 *
 * @param itemId      the {@code tpr_item} id the events refer to
 * @param itemName    the item's technical name (from {@code tpr_item.name})
 * @param itemType    TOOL / PROMPT / RESOURCE
 * @param eventCount  total number of {@code tpr_usage} rows for the item in range
 * @param uniqueUsers distinct users that produced those events
 */
public record ItemUsageStat(UUID itemId,
                            String itemName,
                            String itemType,
                            long eventCount,
                            long uniqueUsers) {
}
