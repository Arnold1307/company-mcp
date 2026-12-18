package de.papplic.ccr.metrics;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Exports a last-poll timestamp and current sequence backlog for each active feed consumer. */
@Slf4j
@Component
public class EventFeedMetricsExporter {

    private static final String LAST_POLL_METRIC = "sdlc_event_feed_last_poll_timestamp_seconds";
    private static final String BACKLOG_METRIC = "sdlc_event_feed_backlog_events";
    private static final String CONSUMER_TAG = "consumer_id";

    private final EventFeedConsumerMetricsRepository repository;
    private final MeterRegistry registry;
    private final ConcurrentHashMap<UUID, ConsumerMeters> meters = new ConcurrentHashMap<>();

    public EventFeedMetricsExporter(EventFeedConsumerMetricsRepository repository, MeterRegistry registry) {
        this.repository = repository;
        this.registry = registry;
    }

    @Scheduled(fixedDelayString = "${company-mcp.observability.event-feed.refresh-interval:60000}",
            initialDelay = 0)
    public void refresh() {
        try {
            var consumers = repository.findActiveConsumers();
            Set<UUID> activeIds = new HashSet<>();
            for (var consumer : consumers) {
                activeIds.add(consumer.consumerId());
                ConsumerMeters consumerMeters = meters.computeIfAbsent(
                        consumer.consumerId(), this::registerMeters);
                consumerMeters.lastPollTimestampSeconds().set(
                        Math.round(consumer.lastPollTimestampSeconds()));
                consumerMeters.backlogEvents().set(consumer.backlogEvents());
            }
            meters.forEach((consumerId, consumerMeters) -> {
                if (!activeIds.contains(consumerId) && meters.remove(consumerId, consumerMeters)) {
                    registry.remove(consumerMeters.lastPollMeter());
                    registry.remove(consumerMeters.backlogMeter());
                }
            });
        } catch (RuntimeException exception) {
            log.warn("Could not refresh event-feed consumer metrics; retaining last sample ({})",
                    exception.getClass().getSimpleName());
        }
    }

    private ConsumerMeters registerMeters(UUID consumerId) {
        String consumerTag = consumerId.toString();
        AtomicLong lastPollTimestampSeconds = new AtomicLong();
        AtomicLong backlogEvents = new AtomicLong();
        Meter lastPollMeter = Gauge.builder(
                        LAST_POLL_METRIC, lastPollTimestampSeconds, AtomicLong::doubleValue)
                .tag(CONSUMER_TAG, consumerTag)
                .register(registry);
        Meter backlogMeter = Gauge.builder(BACKLOG_METRIC, backlogEvents, AtomicLong::doubleValue)
                .tag(CONSUMER_TAG, consumerTag)
                .register(registry);
        return new ConsumerMeters(lastPollTimestampSeconds, backlogEvents, lastPollMeter, backlogMeter);
    }

    private record ConsumerMeters(
            AtomicLong lastPollTimestampSeconds,
            AtomicLong backlogEvents,
            Meter lastPollMeter,
            Meter backlogMeter) {}
}
