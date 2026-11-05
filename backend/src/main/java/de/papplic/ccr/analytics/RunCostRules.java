package de.papplic.ccr.analytics;

import de.papplic.ccr.models.DataClassification;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Pattern;

/** Grenzen für eine Kostenmeldung, bevor sie gespeichert wird. */
final class RunCostRules {

    static final Pattern LAUF_REF = Pattern.compile("^[A-Za-z0-9._+/-]{1,80}$");
    static final Pattern SKILL_HASH = Pattern.compile("^[a-f0-9]{64}$");
    static final Pattern MODEL_ID = Pattern.compile("^[A-Za-z0-9._/:-]{1,120}$");
    static final BigDecimal MAX = new BigDecimal("99999999.9999");

    private RunCostRules() {
    }

    static String laufRef(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("laufRef is required");
        }
        String trimmed = raw.trim();
        if (!LAUF_REF.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("laufRef must match ^[A-Za-z0-9._+/-]{1,80}$");
        }
        return trimmed;
    }

    static BigDecimal cost(BigDecimal raw) {
        if (raw == null) {
            throw new IllegalArgumentException("costEur is required");
        }
        BigDecimal normalized = raw.stripTrailingZeros();
        if (normalized.scale() < 0) {
            normalized = normalized.setScale(0);
        }
        if (normalized.scale() > 4) {
            throw new IllegalArgumentException("costEur has more than 4 decimal places");
        }
        if (normalized.signum() < 0) {
            throw new IllegalArgumentException("costEur must be >= 0");
        }
        if (normalized.compareTo(MAX) > 0) {
            throw new IllegalArgumentException("costEur must be <= 99999999.9999");
        }
        return normalized.setScale(4, RoundingMode.UNNECESSARY);
    }

    /** Optional. Ein leerer Wert bedeutet: kein Skill-Bezug. */
    static String skillHash(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!SKILL_HASH.matcher(normalized).matches()) {
            throw new IllegalArgumentException("skillHash must match ^[a-f0-9]{64}$");
        }
        return normalized;
    }

    /** Optional. Ein leerer Wert bedeutet: kein Modellbezug. */
    static String modelId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!MODEL_ID.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("modelId must match ^[A-Za-z0-9._/:-]{1,120}$");
        }
        return trimmed;
    }

    /**
     * Datenklasse ist Pflicht, sobald ein Modell angegeben ist. Ohne Modell wird sie nicht
     * gespeichert, weil sie sonst nichts prüft.
     */
    static DataClassification classification(String modelId, String raw) {
        if (modelId == null) {
            if (raw != null && !raw.isBlank()) {
                throw new IllegalArgumentException("dataClassification requires a modelId");
            }
            return null;
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("dataClassification is required with a modelId");
        }
        return DataClassification.parse(raw);
    }
}
