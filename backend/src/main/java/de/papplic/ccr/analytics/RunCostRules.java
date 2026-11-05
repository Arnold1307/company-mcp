package de.papplic.ccr.analytics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/** Grenzen für eine Kostenmeldung, bevor sie gespeichert wird. */
final class RunCostRules {

    static final Pattern LAUF_REF = Pattern.compile("^[A-Za-z0-9._+/-]{1,80}$");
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
}
