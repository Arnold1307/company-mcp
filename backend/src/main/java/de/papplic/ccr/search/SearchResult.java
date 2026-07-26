package de.papplic.ccr.search;

import java.util.UUID;

/**
 * One hybrid-search hit.
 *
 * @param itemId    owning {@code tpr_item}
 * @param versionId the matched {@code tpr_item_version}
 * @param itemName  the item's technical name
 * @param score     relevance in {@code [0,1]} -- cosine similarity for vector
 *                  hits, normalised {@code ts_rank} for full-text hits
 * @param snippet   leading excerpt of the matched version content
 */
public record SearchResult(
        UUID itemId,
        UUID versionId,
        String itemName,
        double score,
        String snippet) {
}
