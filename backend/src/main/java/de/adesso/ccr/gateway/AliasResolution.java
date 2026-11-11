package de.adesso.ccr.gateway;

import de.adesso.ccr.models.ApprovedModel;
import de.adesso.ccr.models.DataClassification;

/**
 * Successful alias resolution for a tenant and data class.
 */
public record AliasResolution(
        String alias,
        DataClassification dataClassification,
        ApprovedModel model,
        ApprovedModel fallback,
        int timeoutMs
) {
}
