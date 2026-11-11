package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;

/**
 * Stored gateway alias row: alias × data class → primary model and optional fallback.
 */
public record ModelAlias(
        String alias,
        DataClassification dataClassification,
        String modelId,
        String fallbackModelId,
        int timeoutMs
) {
}
