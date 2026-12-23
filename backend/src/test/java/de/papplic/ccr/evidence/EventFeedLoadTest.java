package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.portal.ServiceTokenService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in PostgreSQL performance check: -Dcompany.mcp.load-test=true -Dtest=EventFeedLoadTest. */
@SpringBootTest
@EnabledIfSystemProperty(named = "company.mcp.load-test", matches = "true")
class EventFeedLoadTest extends BaseIntegrationTest {

    private static final int EVENT_COUNT = 1_000_000;
    private static final int PAGE_SIZE = 500;
    private static final int WARMUP_REQUESTS = 10;
    private static final int MEASURED_REQUESTS = 100;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TenantContext tenantContext;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ServiceTokenService serviceTokenService;

    @Autowired
    private EventFeedService eventFeedService;

    @Test
    void p95IsBelow300msFor500EventsWithOneMillionStored() {
        UUID tenantId = createTenant();
        ServiceTokenService.IssuedToken consumer = serviceTokenService.create(
                tenantId, "event-feed-load-test", Set.of(ServiceTokenService.SCOPE_EVENTS_READ));
        int inserted = transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return entityManager.createNativeQuery("""
                            INSERT INTO sdlc_event
                                (event_id, tenant_id, seq, event_type, occurred_at, received_at, trace_id,
                                 source_system, source_instance, content_sha256, envelope)
                            SELECT md5(CAST(:seed AS text) || ':' || i::text)::uuid,
                                   :tenantId,
                                   i,
                                   'release.deployed',
                                   statement_timestamp(),
                                   statement_timestamp(),
                                   '4bf92f3577b34da6a3ce929d0e0e4736',
                                   'load-test',
                                   'load-test-1',
                                   'sha256:' || repeat('0', 64),
                                   '{"payload":{"environment":"load"}}'::jsonb
                            FROM generate_series(1, :eventCount) AS series(i)
                            """)
                    .setParameter("seed", UUID.randomUUID().toString())
                    .setParameter("tenantId", tenantId)
                    .setParameter("eventCount", EVENT_COUNT)
                    .executeUpdate();
        });
        assertThat(inserted).isEqualTo(EVENT_COUNT);

        for (int i = 0; i < WARMUP_REQUESTS; i++) {
            assertPage(consumer.id(), tenantId, i * PAGE_SIZE);
        }

        List<Long> samplesNanos = new ArrayList<>(MEASURED_REQUESTS);
        for (int i = 0; i < MEASURED_REQUESTS; i++) {
            long cursor = (long) i * (EVENT_COUNT / MEASURED_REQUESTS);
            long startedAt = System.nanoTime();
            assertPage(consumer.id(), tenantId, cursor);
            samplesNanos.add(System.nanoTime() - startedAt);
        }
        samplesNanos.sort(Comparator.naturalOrder());
        double p95Millis = samplesNanos.get((int) Math.ceil(MEASURED_REQUESTS * 0.95) - 1) / 1_000_000.0;
        System.out.printf("event-feed benchmark: rows=%d limit=%d samples=%d p95=%.2fms%n",
                EVENT_COUNT, PAGE_SIZE, MEASURED_REQUESTS, p95Millis);
        assertThat(p95Millis).isLessThan(300.0);
    }

    private void assertPage(UUID consumerId, UUID tenantId, long cursor) {
        EventFeedService.FeedPage page = eventFeedService.read(
                consumerId, tenantId, cursor, PAGE_SIZE, List.of("release.deployed"),
                null, null, null);
        assertThat(page.events()).hasSize(PAGE_SIZE);
        assertThat(page.hasMore()).isTrue();
    }

    private UUID createTenant() {
        UUID tenantId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> entityManager.createNativeQuery(
                        "INSERT INTO tenant (id, slug, name) VALUES (:id, :slug, 'Feed load test')")
                .setParameter("id", tenantId)
                .setParameter("slug", "feed-load-" + tenantId.toString().substring(0, 8))
                .executeUpdate());
        return tenantId;
    }
}
