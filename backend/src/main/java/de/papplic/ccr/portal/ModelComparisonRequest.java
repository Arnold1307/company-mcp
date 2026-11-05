package de.papplic.ccr.portal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Comparison result submitted by a caller. Prompt, input, and output are not accepted.
 * Unknown JSON properties are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ModelComparisonRequest(
        java.util.UUID tenantId,
        String modelId,
        String modelVersion,
        String dataClassification,
        String datasetVersion,
        String skillHash,
        Double qualityScore,
        Double costEur
) {
}
