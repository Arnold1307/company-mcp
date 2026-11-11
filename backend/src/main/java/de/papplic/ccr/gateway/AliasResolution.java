package de.papplic.ccr.gateway;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;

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
