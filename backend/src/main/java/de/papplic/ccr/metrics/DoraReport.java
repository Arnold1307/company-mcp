package de.papplic.ccr.metrics;

import java.time.LocalDate;
import java.util.List;

/**
 * DORA-Kennzahlen eines Mandanten für einen Zeitraum (UTC, beide Enden inklusive).
 *
 * <p>Nicht messbar ist als {@code null} bzw. als Anzahl ausgewiesen, nie als 0:
 * {@code changeFailure.rate} ist {@code null}, wenn kein Release deployt wurde, und
 * {@code leadTime.medianHours} ist {@code null}, wenn keine Spec messbar ist.
 */
public record DoraReport(
        LocalDate from,
        LocalDate to,
        DeploymentFrequency deploymentFrequency,
        ChangeFailure changeFailure,
        LeadTime leadTime) {

    /** Anzahl {@code release.deployed} je Tag. Tage ohne Deploy fehlen (dünne Reihe). */
    public record DeploymentFrequency(long total, List<DayCount> perDay) {}

    public record DayCount(LocalDate date, long count) {}

    /** Änderungsfehlerrate: {@code release.rolled_back} geteilt durch {@code release.deployed}. */
    public record ChangeFailure(long deployed, long rolledBack, Double rate) {}

    /**
     * Durchlaufzeit von {@code spec.approved} bis zum ersten {@code release.deployed} mit gleicher
     * {@code spec_ref.ref} und {@code spec_ref.version}. Gezählt werden Specs, nicht Ereignisse.
     */
    public record LeadTime(int measured, int notMeasurable, Double medianHours) {}
}
