package de.papplic.ccr.metrics;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/** Reads the minimal cross-tenant consumer metrics exposed by the database function. */
@Repository
@RequiredArgsConstructor
public class EventFeedConsumerMetricsRepository {

    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;

    public List<ConsumerMetric> findActiveConsumers() {
        return transactionTemplate.execute(status -> {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = entityManager.createNativeQuery("""
                            SELECT consumer_id, last_poll_timestamp_seconds, backlog_events
                            FROM tpr_event_feed_consumer_metrics()
                            """)
                    .getResultList();
            return rows.stream()
                    .map(row -> new ConsumerMetric(
                            row[0] instanceof UUID id ? id : UUID.fromString(row[0].toString()),
                            ((Number) row[1]).doubleValue(),
                            ((Number) row[2]).longValue()))
                    .toList();
        });
    }

    public record ConsumerMetric(UUID consumerId, double lastPollTimestampSeconds, long backlogEvents) {}
}
