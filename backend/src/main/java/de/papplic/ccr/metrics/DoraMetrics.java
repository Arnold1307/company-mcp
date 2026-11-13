package de.papplic.ccr.metrics;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Reine Berechnung der DORA-Kennzahlen aus Ereignis-Records (WS-22 A-7, WS-07 K-1).
 *
 * <p>Ohne Datenbank und ohne Spring. Die Abfrage liefert die Ereignisse, diese Funktion rechnet.
 * Zeitraum: {@code from} bis {@code to}, beide Tage inklusive, in UTC.
 *
 * <p>Festlegungen:
 * <ul>
 *   <li>Häufigkeit und Fehlerrate zählen nur Ereignisse im Zeitraum.</li>
 *   <li>Durchlaufzeit misst die Specs, deren {@code spec.approved} im Zeitraum liegt. Der Deploy
 *       muss danach liegen und darf auch nach {@code to} liegen, sonst wäre die Messung abgeschnitten.</li>
 * </ul>
 */
public final class DoraMetrics {

    public static final String RELEASE_DEPLOYED = "release.deployed";
    public static final String RELEASE_ROLLED_BACK = "release.rolled_back";
    public static final String SPEC_APPROVED = "spec.approved";

    private DoraMetrics() {}

    /** Prüft den Zeitraum. Wirft {@link IllegalArgumentException}, wenn er fehlt oder rückwärts läuft. */
    public static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("from und to sind Pflicht");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("to liegt vor from");
        }
    }

    public static DoraReport compute(List<DeliveryEvent> events, LocalDate from, LocalDate to) {
        validateRange(from, to);
        Instant start = from.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant endExclusive = to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        List<DeliveryEvent> deployed = inWindow(events, RELEASE_DEPLOYED, start, endExclusive);
        long rolledBack = inWindow(events, RELEASE_ROLLED_BACK, start, endExclusive).size();

        return new DoraReport(from, to,
                deploymentFrequency(deployed),
                changeFailure(deployed.size(), rolledBack),
                leadTime(events, start, endExclusive));
    }

    private static DoraReport.DeploymentFrequency deploymentFrequency(List<DeliveryEvent> deployed) {
        TreeMap<LocalDate, Long> perDay = new TreeMap<>();
        for (DeliveryEvent e : deployed) {
            perDay.merge(e.occurredAt().atZone(ZoneOffset.UTC).toLocalDate(), 1L, Long::sum);
        }
        List<DoraReport.DayCount> days = new ArrayList<>(perDay.size());
        perDay.forEach((day, count) -> days.add(new DoraReport.DayCount(day, count)));
        return new DoraReport.DeploymentFrequency(deployed.size(), days);
    }

    private static DoraReport.ChangeFailure changeFailure(long deployed, long rolledBack) {
        Double rate = deployed == 0 ? null : round(rolledBack / (double) deployed, 4);
        return new DoraReport.ChangeFailure(deployed, rolledBack, rate);
    }

    private static DoraReport.LeadTime leadTime(List<DeliveryEvent> events, Instant start, Instant endExclusive) {
        // Erste Freigabe je Spec im Zeitraum.
        Map<SpecKey, Instant> approvals = new HashMap<>();
        for (DeliveryEvent e : inWindow(events, SPEC_APPROVED, start, endExclusive)) {
            if (e.specRef() == null || e.specVersion() == null) {
                continue;
            }
            approvals.merge(new SpecKey(e.specRef(), e.specVersion()), e.occurredAt(),
                    (a, b) -> a.isBefore(b) ? a : b);
        }

        // Alle Deploys je Spec, für die Suche nach dem ersten Deploy nach der Freigabe.
        Map<SpecKey, List<Instant>> deploys = new HashMap<>();
        for (DeliveryEvent e : events) {
            if (RELEASE_DEPLOYED.equals(e.eventType()) && e.specRef() != null && e.specVersion() != null) {
                deploys.computeIfAbsent(new SpecKey(e.specRef(), e.specVersion()), k -> new ArrayList<>())
                        .add(e.occurredAt());
            }
        }

        List<Double> hours = new ArrayList<>();
        int notMeasurable = 0;
        for (Map.Entry<SpecKey, Instant> approval : approvals.entrySet()) {
            Optional<Instant> firstDeploy = deploys.getOrDefault(approval.getKey(), List.of()).stream()
                    .filter(t -> !t.isBefore(approval.getValue()))
                    .min(Comparator.naturalOrder());
            if (firstDeploy.isPresent()) {
                hours.add(Duration.between(approval.getValue(), firstDeploy.get()).toSeconds() / 3600.0);
            } else {
                notMeasurable++;
            }
        }
        return new DoraReport.LeadTime(hours.size(), notMeasurable, median(hours));
    }

    private static Double median(List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<Double> sorted = values.stream().sorted().toList();
        int n = sorted.size();
        double median = n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
        return round(median, 2);
    }

    private static List<DeliveryEvent> inWindow(List<DeliveryEvent> events, String type, Instant start, Instant endExclusive) {
        return events.stream()
                .filter(e -> type.equals(e.eventType()))
                .filter(e -> !e.occurredAt().isBefore(start) && e.occurredAt().isBefore(endExclusive))
                .toList();
    }

    private static double round(double value, int decimals) {
        double factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }

    private record SpecKey(String ref, int version) {}
}
