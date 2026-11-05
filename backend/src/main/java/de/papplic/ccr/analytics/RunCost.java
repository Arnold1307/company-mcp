package de.papplic.ccr.analytics;

import java.math.BigDecimal;

/**
 * Summe der gemeldeten Kosten für ein Ticket oder einen Agentenlauf.
 *
 * @param laufRef    vom Client vergebener Schlüssel
 * @param costEur    Summe in Euro
 * @param eventCount Anzahl der Meldungen in der Summe
 */
public record RunCost(String laufRef, BigDecimal costEur, long eventCount) {
}
