package de.papplic.ccr.analytics;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Ein einzelner gemeldeter Lauf mit seinem Bezug zu Skill-Version, Modell und Datenklasse.
 * {@code skillHash}, {@code modelId} und {@code dataClassification} sind optional.
 */
public record RunLedgerEntry(
        String laufRef,
        String skillHash,
        String modelId,
        String dataClassification,
        BigDecimal costEur,
        Instant createdAt) {
}
