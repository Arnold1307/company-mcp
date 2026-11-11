package de.adesso.ccr.gateway;

import de.adesso.ccr.models.DataClassification;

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
