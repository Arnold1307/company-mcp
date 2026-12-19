package de.papplic.ccr.evidence;

import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Tenant-scoped cursor reader for the append-only SDLC event store (WS-24). */
@Service
@RequiredArgsConstructor
public class EventFeedService {

    public static final int MAX_LIMIT = 500;
    public static final int MAX_TYPES = 50;
    private static final Pattern EVENT_TYPE = Pattern.compile("[a-z][a-z0-9_]*\\.[a-z][a-z0-9_]*");

    private final EntityManager entityManager;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public record FeedEvent(long seq, UUID eventId, String eventType,
                            Instant occurredAt, Instant receivedAt, JsonNode envelope) {}

    public record FeedPage(List<FeedEvent> events, long nextCursor, boolean hasMore) {
        public FeedPage {
            events = List.copyOf(events);
        }
    }

    public FeedPage read(UUID consumerId, UUID tenantId, long after, int limit, List<String> types,
                         String service, String environment, String specRef) {
        if (consumerId == null || tenantId == null || after < 0 || limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("Invalid event-feed query");
        }
        List<String> eventTypes = types == null ? List.of() : types.stream().distinct().toList();
        if (eventTypes.size() > MAX_TYPES) {
            throw new IllegalArgumentException("At most " + MAX_TYPES + " event types can be requested");
        }
        if (eventTypes.stream().anyMatch(type -> type == null || !EVENT_TYPE.matcher(type).matches())) {
            throw new IllegalArgumentException("Invalid event type filter");
        }
        if (tooLong(service, 120) || tooLong(environment, 120) || tooLong(specRef, 256)) {
            throw new IllegalArgumentException("Event-feed filter value exceeds its maximum length");
        }

        FeedPage result = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            StringBuilder sql = new StringBuilder("""
                    SELECT seq, event_id, event_type, occurred_at, received_at, CAST(envelope AS text)
                    FROM sdlc_event
                    WHERE tenant_id = :tenantId AND seq > :after
                    """);
            if (!eventTypes.isEmpty()) {
                sql.append(" AND event_type IN (");
                for (int i = 0; i < eventTypes.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    sql.append(":eventType").append(i);
                }
                sql.append(')');
            }
            if (service != null) {
                sql.append(" AND (source_system = :service OR envelope #>> '{payload,service}' = :service)");
            }
            if (environment != null) {
                sql.append(" AND envelope #>> '{payload,environment}' = :environment");
            }
            if (specRef != null) {
                sql.append(" AND spec_ref = :specRef");
            }
            sql.append(" ORDER BY seq LIMIT :fetchLimit");

            var query = entityManager.createNativeQuery(sql.toString())
                    .setParameter("tenantId", tenantId)
                    .setParameter("after", after)
                    .setParameter("fetchLimit", limit + 1);
            for (int i = 0; i < eventTypes.size(); i++) {
                query.setParameter("eventType" + i, eventTypes.get(i));
            }
            if (service != null) {
                query.setParameter("service", service);
            }
            if (environment != null) {
                query.setParameter("environment", environment);
            }
            if (specRef != null) {
                query.setParameter("specRef", specRef);
            }

            @SuppressWarnings("unchecked")
            List<Object[]> rows = query.getResultList();
            boolean hasMore = rows.size() > limit;
            List<FeedEvent> events = new ArrayList<>(Math.min(rows.size(), limit));
            for (int i = 0; i < Math.min(rows.size(), limit); i++) {
                Object[] row = rows.get(i);
                events.add(new FeedEvent(
                        ((Number) row[0]).longValue(),
                        row[1] instanceof UUID id ? id : UUID.fromString(row[1].toString()),
                        (String) row[2],
                        EventStoreService.toInstant(row[3]),
                        EventStoreService.toInstant(row[4]),
                        parseEnvelope((String) row[5])));
            }
            long nextCursor = events.isEmpty() ? after : events.getLast().seq();
            int updatedConsumers = entityManager.createNativeQuery("""
                            INSERT INTO sdlc_event_feed_consumer_state
                                (consumer_id, tenant_id, last_polled_at, last_cursor)
                            VALUES (:consumerId, :tenantId, clock_timestamp(), :cursor)
                            ON CONFLICT (consumer_id) DO UPDATE
                            SET last_polled_at = clock_timestamp(),
                                last_cursor = EXCLUDED.last_cursor
                            WHERE sdlc_event_feed_consumer_state.tenant_id = EXCLUDED.tenant_id
                            """)
                    .setParameter("consumerId", consumerId)
                    .setParameter("tenantId", tenantId)
                    .setParameter("cursor", nextCursor)
                    .executeUpdate();
            if (updatedConsumers != 1) {
                throw new IllegalStateException("Could not record event-feed consumer poll");
            }
            return new FeedPage(events, nextCursor, hasMore);
        });
        if (result == null) {
            throw new IllegalStateException("Event-feed transaction returned no result");
        }
        return result;
    }

    private JsonNode parseEnvelope(String envelope) {
        return objectMapper.readTree(envelope);
    }

    private static boolean tooLong(String value, int maxLength) {
        return value != null && value.length() > maxLength;
    }
}
