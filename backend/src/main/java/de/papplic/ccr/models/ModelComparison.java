package de.papplic.ccr.models;

import java.time.Instant;
import java.util.UUID;

/**
 * One stored model and skill comparison. No prompt, input, or output is kept.
 */
public record ModelComparison(
        UUID id,
        String modelId,
        String modelVersion,
        DataClassification dataClassification,
        String datasetVersion,
        String skillHash,
        double qualityScore,
        double costEur,
        Instant recordedAt
) {
}
