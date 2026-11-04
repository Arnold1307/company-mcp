package de.papplic.ccr.models;

/**
 * Definition of an approved LLM model within the corporate model registry.
 */
public record ApprovedModel(
        String modelId,
        String displayName,
        String provider,
        DataClassification maxClassification,
        String hostingType,
        String description,
        boolean active
) {
    public boolean allowsClassification(DataClassification classification) {
        return active && (classification == null || maxClassification.allows(classification));
    }
}
