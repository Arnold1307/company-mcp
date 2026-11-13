package de.papplic.ccr.metrics;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/** Liefert die DORA-Kennzahlen eines Mandanten: Abfrage über {@link DeliveryEventRepository}, Rechnung in {@link DoraMetrics}. */
@Service
@RequiredArgsConstructor
public class DoraMetricsService {

    private final DeliveryEventRepository repository;

    public DoraReport report(UUID tenantId, LocalDate from, LocalDate to) {
        DoraMetrics.validateRange(from, to);
        return DoraMetrics.compute(repository.findSince(tenantId, from.atStartOfDay(ZoneOffset.UTC).toInstant()), from, to);
    }
}
