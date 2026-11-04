package de.papplic.ccr.models;

/**
 * Result of checking a model's compliance against a data classification.
 */
public record ModelComplianceResult(
        boolean approved,
        String modelId,
        DataClassification requestedClassification,
        DataClassification maxApprovedClassification,
        String message
) {}
