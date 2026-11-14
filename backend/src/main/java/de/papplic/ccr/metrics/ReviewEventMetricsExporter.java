package de.papplic.ccr.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Exports rolling 28-day event counts for exactly one explicitly configured tenant. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "company-mcp.observability.review-events", name = "enabled", havingValue = "true")
public class ReviewEventMetricsExporter {

    private final ReviewEventMetricsRepository repository;
    private final UUID tenantId;
    private final AtomicLong started = new AtomicLong();
    private final AtomicLong completed = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();

    public ReviewEventMetricsExporter(ReviewEventMetricsRepository repository, MeterRegistry registry,
                                      @Value("${company-mcp.observability.review-events.tenant-id}") String tenantId) {
        this.repository = repository;
        this.tenantId = UUID.fromString(tenantId);
        Gauge.builder("pruefstand_review_started_events_28d", started, AtomicLong::doubleValue).register(registry);
        Gauge.builder("pruefstand_review_completed_events_28d", completed, AtomicLong::doubleValue).register(registry);
        Gauge.builder("pruefstand_review_failed_events_28d", failed, AtomicLong::doubleValue).register(registry);
    }

    @Scheduled(fixedDelayString = "${company-mcp.observability.review-events.refresh-interval:60000}", initialDelay = 0)
    public void refresh() {
        try {
            ReviewEventCounts counts = repository.countSince(tenantId, Instant.now().minus(28, ChronoUnit.DAYS));
            started.set(counts.started());
            completed.set(counts.completed());
            failed.set(counts.failed());
        } catch (RuntimeException exception) {
            // Preserve the last successful sample. Do not log tenant identifiers or event contents.
            log.warn("Could not refresh Prüfstand event metrics; retaining last sample ({})",
                    exception.getClass().getSimpleName());
        }
    }
}
