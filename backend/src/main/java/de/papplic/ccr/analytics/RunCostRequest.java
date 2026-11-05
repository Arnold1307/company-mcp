package de.papplic.ccr.analytics;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Vom Dienst (Agenten-Runtime) gemeldeter Lauf. {@code tenantId} ist Pflicht, weil der
 * Dienst-Token keinen Mandanten trägt. {@code skillHash}, {@code modelId} und
 * {@code dataClassification} sind optional. Ein Modell braucht eine Datenklasse.
 * Weitere JSON-Felder werden ignoriert.
 */
public record RunCostRequest(
        UUID tenantId,
        String laufRef,
        BigDecimal costEur,
        String skillHash,
        String modelId,
        String dataClassification) {
}
