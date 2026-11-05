package de.papplic.ccr.analytics;

import java.math.BigDecimal;

/** Vom Client gemeldete Kosten. Weitere JSON-Felder werden ignoriert. */
public record RunCostRequest(String laufRef, BigDecimal costEur) {
}
