package de.papplic.ccr.models;

import java.util.Locale;

/**
 * Data classification levels for governance and model access control.
 * Ranked hierarchically: PUBLIC < INTERNAL < CONFIDENTIAL < RESTRICTED.
 */
public enum DataClassification {
    PUBLIC,
    INTERNAL,
    CONFIDENTIAL,
    RESTRICTED;

    /**
     * Checks if this classification level is at least as high as the required classification,
     * meaning a model approved for this classification can handle the required classification.
     */
    public boolean allows(DataClassification required) {
        if (required == null) {
            return true;
        }
        return this.ordinal() >= required.ordinal();
    }

    /**
     * Parses a string representation case-insensitively. Defaults to INTERNAL if null/blank.
     */
    public static DataClassification parse(String value) {
        if (value == null || value.isBlank()) {
            return INTERNAL;
        }
        try {
            return DataClassification.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown data classification: '" + value +
                    "'. Allowed values: PUBLIC, INTERNAL, CONFIDENTIAL, RESTRICTED", e);
        }
    }
}
