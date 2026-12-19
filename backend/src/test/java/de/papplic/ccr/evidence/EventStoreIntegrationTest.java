package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.metrics.EventFeedMetricsExporter;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.papplic.ccr.portal.ServiceTokenService;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WS-06 T2: Ereignisspeicher für sdlc-event/v1 (Spec A-1, AK-4).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EventStoreIntegrationTest extends BaseIntegrationTest {

    private static final String EVENTS = "/api/v1/events";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private EventFeedMetricsExporter eventFeedMetricsExporter;

    @Autowired
    private ServiceTokenService serviceTokenService;

    @Autowired
    private EventStoreService eventStoreService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void newEvent_isAccepted_with_201() {
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "Ausgangswert"), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isEqualTo(201)
                .expectBody()
                .jsonPath("$.status").isEqualTo("accepted")
                .jsonPath("$.event_id").isEqualTo(eventId)
                .jsonPath("$.receiver").isEqualTo("company-mcp")
                .jsonPath("$.received_at").exists();
    }

    @Test
    void sameEventAgain_isDuplicate_with_200_and_no_second_row() {
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "gleich"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isEqualTo(201);

        post(event(eventId, "gleich"), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("duplicate");

        Long rows = transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            return ((Number) entityManager.createNativeQuery(
                    "SELECT COUNT(*) FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .getSingleResult()).longValue();
        });
        org.assertj.core.api.Assertions.assertThat(rows).isEqualTo(1L);
    }

    @Test
    void sameEventIdWithDifferentContent_is_conflict_with_409() {
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "original"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isEqualTo(201);

        post(event(eventId, "verändert"), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.status").isEqualTo("rejected")
                .jsonPath("$.reason").isEqualTo("EVENT_ID_CONFLICT");
    }

    @Test
    void sameEventIdInOtherTenant_is_conflict_and_is_not_stored_again() {
        String eventId = UUID.randomUUID().toString();
        UUID otherTenant = createTenant();
        post(event(eventId, "mandant-a"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isEqualTo(201);

        // Identischer Inhalt, aber anderer Mandant: die Zeile ist für ihn unsichtbar (RLS).
        // Das darf weder als duplicate gelten noch eine zweite Zeile erzeugen.
        post(event(eventId, "mandant-a"), otherTenant.toString())
                .expectStatus().isEqualTo(409)
                .expectBody()
                .jsonPath("$.status").isEqualTo("rejected")
                .jsonPath("$.reason").isEqualTo("EVENT_ID_CONFLICT");

        Long visibleToFirst = countRows(TestSeeds.TENANT_PAPPLIC, eventId);
        Long visibleToOther = countRows(otherTenant, eventId);
        org.assertj.core.api.Assertions.assertThat(visibleToFirst).isEqualTo(1L);
        org.assertj.core.api.Assertions.assertThat(visibleToOther).isZero();
    }

    @Test
    void unknownTenant_is_rejected_with_400_and_nothing_is_stored() {
        String eventId = UUID.randomUUID().toString();
        String unknownTenant = UUID.randomUUID().toString();

        post(event(eventId, "unbekannter-mandant"), unknownTenant)
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo("rejected")
                .jsonPath("$.reason").isEqualTo("TENANT_UNKNOWN");

        org.assertj.core.api.Assertions.assertThat(countRows(UUID.fromString(unknownTenant), eventId)).isZero();
    }

    /** Legt einen zweiten Mandanten an, damit der Fremdschlüssel auf tenant(id) erfüllt ist. */
    private UUID createTenant() {
        UUID id = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> entityManager.createNativeQuery(
                        "INSERT INTO tenant (id, slug, name) VALUES (:id, :slug, 'Fremdmandant (Test)')")
                .setParameter("id", id)
                .setParameter("slug", "fremd-" + id.toString().substring(0, 8))
                .executeUpdate());
        return id;
    }

    private Long countRows(UUID tenantId, String eventId) {
        return transactionTemplate.execute(status -> {
            activate(tenantId);
            return ((Number) entityManager.createNativeQuery(
                            "SELECT COUNT(*) FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .getSingleResult()).longValue();
        });
    }

    @Test
    void uppercaseTraceId_is_rejected_with_400_schema_invalid() {
        String body = event(UUID.randomUUID().toString(), "x")
                .replace(TRACE_ID, TRACE_ID.toUpperCase());
        post(body, TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo("rejected")
                .jsonPath("$.reason").value(reason -> org.assertj.core.api.Assertions.assertThat(
                        reason.toString()).startsWith("SCHEMA_INVALID"));
    }

    @Test
    void schemaViolation_increments_counter_labelled_by_type_and_source() {
        double before = schemaViolations("spec.approved", "speclab");
        String body = event(UUID.randomUUID().toString(), "x")
                .replace(TRACE_ID, TRACE_ID.toUpperCase());
        post(body, TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isBadRequest();

        assertThat(schemaViolations("spec.approved", "speclab")).isEqualTo(before + 1);
    }

    @Test
    void schemaViolation_with_untrusted_labels_is_counted_as_unknown() {
        double before = schemaViolations("unknown", "unknown");
        String body = event(UUID.randomUUID().toString(), "x")
                .replace("\"event_type\": \"spec.approved\"", "\"event_type\": \"Bad Type!\"")
                .replace("\"system\": \"speclab\"", "\"system\": \"Sender With Spaces\"")
                .replace(TRACE_ID, TRACE_ID.toUpperCase());
        post(body, TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isBadRequest();

        assertThat(schemaViolations("unknown", "unknown")).isEqualTo(before + 1);
    }

    private double schemaViolations(String type, String source) {
        var counter = meterRegistry.find(EventStoreService.SCHEMA_VIOLATION_METRIC)
                .tags("type", type, "source", source)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }

    @Test
    void unknownTopLevelField_is_rejected_with_400() {
        String body = event(UUID.randomUUID().toString(), "x")
                .replaceFirst("\\{", "{\"unbekannt\":true,");
        post(body, TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo("rejected");
    }

    @Test
    void missingServiceToken_is_401() {
        webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(event(UUID.randomUUID().toString(), "x"))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void missingTenantHeader_is_400() {
        webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .bodyValue(event(UUID.randomUUID().toString(), "x"))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void storedEvent_cannot_be_updated_or_deleted() {
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "unveraenderlich"), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isEqualTo(201);

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery(
                            "UPDATE sdlc_event SET task_ref = 'manipuliert' WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .executeUpdate();
        })).hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery("DELETE FROM sdlc_event WHERE event_id = CAST(:id AS uuid)")
                    .setParameter("id", eventId)
                    .executeUpdate();
        })).hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");
    }

    @Test
    void storedEvent_is_found_by_id_for_its_tenant() {
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "lesbar"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isEqualTo(201);

        get(eventId, TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.event_id").isEqualTo(eventId)
                .jsonPath("$.event_type").isEqualTo("spec.approved")
                .jsonPath("$.receiver").isEqualTo("company-mcp")
                .jsonPath("$.received_at").exists();
    }

    @Test
    void unknownEventId_is_404() {
        get(UUID.randomUUID().toString(), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isNotFound()
                .expectBody()
                .jsonPath("$.status").isEqualTo("not_found");
    }

    @Test
    void storedEvent_of_another_tenant_is_404_like_an_unknown_id() {
        String eventId = UUID.randomUUID().toString();
        UUID otherTenant = createTenant();
        post(event(eventId, "mandant-a"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isEqualTo(201);

        get(eventId, otherTenant.toString()).expectStatus().isNotFound();
    }

    @Test
    void feed_paginatesInStorageOrder_andAppliesEnvironmentAndSpecFilters() throws Exception {
        ServiceTokenService.IssuedToken consumer = feedToken(
                TestSeeds.TENANT_PAPPLIC, Set.of(ServiceTokenService.SCOPE_EVENTS_READ));
        long startCursor = currentCursor(TestSeeds.TENANT_PAPPLIC);
        String firstId = UUID.randomUUID().toString();
        String secondId = UUID.randomUUID().toString();
        String thirdId = UUID.randomUUID().toString();
        post(event(firstId, "first", "staging"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();
        post(event(secondId, "second", "dev"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();
        post(event(thirdId, "third", "staging"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();

        String firstResponse = feed(consumer, startCursor, 1, "spec.approved", "staging")
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        JsonNode firstPage = objectMapper.readTree(firstResponse);

        assertThat(firstPage.get("events").size()).isEqualTo(1);
        assertThat(firstPage.get("has_more").booleanValue()).isTrue();
        JsonNode firstEvent = firstPage.get("events").get(0);
        long cursor = firstPage.get("next_cursor").longValue();

        String secondResponse = feed(consumer, cursor, 1, "spec.approved", "staging")
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        JsonNode secondPage = objectMapper.readTree(secondResponse);

        assertThat(secondPage.get("events").size()).isEqualTo(1);
        assertThat(secondPage.get("has_more").booleanValue()).isFalse();
        JsonNode secondEvent = secondPage.get("events").get(0);
        assertThat(firstEvent.get("event_id").stringValue()).isEqualTo(firstId);
        assertThat(secondEvent.get("event_id").stringValue()).isEqualTo(thirdId);
        assertThat(firstEvent.get("seq").longValue()).isLessThan(secondEvent.get("seq").longValue());
    }

    @Test
    void feed_serviceFilterMatchesReleaseServiceAndLegacySourceSystem() throws Exception {
        ServiceTokenService.IssuedToken consumer = feedToken(
                TestSeeds.TENANT_PAPPLIC, Set.of(ServiceTokenService.SCOPE_EVENTS_READ));
        long startCursor = currentCursor(TestSeeds.TENANT_PAPPLIC);
        String releaseId = UUID.randomUUID().toString();
        String sourceId = UUID.randomUUID().toString();
        post(releaseEvent(releaseId, "shop-backend"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();
        post(event(sourceId, "legacy-source"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();

        JsonNode releasePage = objectMapper.readTree(feedByService(
                consumer, startCursor, "release.deployed", "shop-backend")
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody());
        JsonNode sourcePage = objectMapper.readTree(feedByService(
                consumer, startCursor, "spec.approved", "speclab")
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody());

        assertThat(releasePage.get("events").size()).isEqualTo(1);
        assertThat(releasePage.get("events").get(0).get("event_id").stringValue()).isEqualTo(releaseId);
        assertThat(sourcePage.get("events").size()).isEqualTo(1);
        assertThat(sourcePage.get("events").get(0).get("event_id").stringValue()).isEqualTo(sourceId);
    }

    @Test
    void feedPagesExactlyAllMatchingEventsAcrossFourPages() throws Exception {
        ServiceTokenService.IssuedToken consumer = feedToken(
                TestSeeds.TENANT_PAPPLIC, Set.of(ServiceTokenService.SCOPE_EVENTS_READ));
        long startCursor = currentCursor(TestSeeds.TENANT_PAPPLIC);
        List<String> expectedIds = new java.util.ArrayList<>();

        for (int i = 0; i < 1_200; i++) {
            String id = UUID.randomUUID().toString();
            String type = i % 4 == 0 ? "release.deployed" : "test.completed";
            if ("release.deployed".equals(type)) {
                expectedIds.add(id);
            }
            eventStoreService.submit(
                    TestSeeds.TENANT_PAPPLIC,
                    objectMapper.readTree(event(id, "batch-" + i, type, "staging")));
        }

        List<String> receivedIds = new java.util.ArrayList<>();
        long cursor = startCursor;
        int pages = 0;
        boolean hasMore;
        do {
            String response = feed(consumer, cursor, 100, "release.deployed", null)
                    .expectStatus().isOk()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody();
            JsonNode page = objectMapper.readTree(response);
            for (JsonNode event : page.get("events")) {
                receivedIds.add(event.get("event_id").stringValue());
            }
            cursor = page.get("next_cursor").longValue();
            hasMore = page.get("has_more").booleanValue();
            pages++;
        } while (hasMore);

        assertThat(pages).isEqualTo(3);
        assertThat(receivedIds).hasSize(300).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(expectedIds);
    }

    @Test
    void feed_requiresAnExplicitReadScope_andAllScopeForUnfilteredRequests() {
        ServiceTokenService.IssuedToken noScope = feedToken(TestSeeds.TENANT_PAPPLIC, Set.of());
        feedUnfiltered(noScope, 0, 100).expectStatus().isForbidden();

        ServiceTokenService.IssuedToken filteredOnly = feedToken(
                TestSeeds.TENANT_PAPPLIC, Set.of(ServiceTokenService.SCOPE_EVENTS_READ));
        feedUnfiltered(filteredOnly, 0, 100).expectStatus().isForbidden();
    }

    @Test
    void feedUsesTheTokenTenantAndNeverLeaksEventsAcrossTenants() throws Exception {
        UUID otherTenant = createTenant();
        String eventId = UUID.randomUUID().toString();
        post(event(eventId, "private", "staging"), TestSeeds.TENANT_PAPPLIC.toString()).expectStatus().isCreated();
        ServiceTokenService.IssuedToken consumer = feedToken(
                otherTenant, Set.of(ServiceTokenService.SCOPE_EVENTS_READ_ALL));

        JsonNode page = objectMapper.readTree(feedUnfiltered(consumer, 0, 100)
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody());

        assertThat(page.get("events")).isEmpty();
    }

    @Test
    void feedMetrics_arePersistedPerConsumerAndExcludeOtherTenantEvents() {
        UUID otherTenant = createTenant();
        ServiceTokenService.IssuedToken consumer = feedToken(
                otherTenant, Set.of(ServiceTokenService.SCOPE_EVENTS_READ_ALL));
        post(event(UUID.randomUUID().toString(), "other-tenant-event"), TestSeeds.TENANT_PAPPLIC.toString())
                .expectStatus().isCreated();

        eventFeedMetricsExporter.refresh();
        assertThat(feedMetric("sdlc_event_feed_last_poll_timestamp_seconds", consumer.id())).isZero();
        assertThat(feedMetric("sdlc_event_feed_backlog_events", consumer.id())).isZero();

        feedUnfiltered(consumer, 0, 100)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.events").isEmpty();

        eventFeedMetricsExporter.refresh();
        assertThat(feedMetric("sdlc_event_feed_last_poll_timestamp_seconds", consumer.id())).isPositive();
        assertThat(feedMetric("sdlc_event_feed_backlog_events", consumer.id())).isZero();
    }

    @Test
    void feedRejectsGlobalCompatibilityToken() {
        webTestClient.get().uri(EVENTS + "?types=spec.approved")
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void lookup_without_service_token_is_401() {
        webTestClient.get().uri(EVENTS + "/" + UUID.randomUUID())
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .exchange()
                .expectStatus().isUnauthorized();
    }

    private WebTestClient.ResponseSpec get(String eventId, String tenantId) {
        return webTestClient.get().uri(EVENTS + "/" + eventId)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, tenantId)
                .exchange();
    }

    private WebTestClient.ResponseSpec feed(ServiceTokenService.IssuedToken consumer, long after, int limit,
                                             String eventType, String environment) {
        return webTestClient.get().uri(uriBuilder -> {
                    var builder = uriBuilder.path(EVENTS)
                            .queryParam("types", eventType)
                            .queryParam("after", after)
                            .queryParam("limit", limit);
                    if (environment != null) {
                        builder.queryParam("environment", environment)
                                .queryParam("spec_ref", "SPEC-GP-PASSWD");
                    }
                    return builder.build();
                })
                .header(ServiceTokenGuard.HEADER, consumer.token())
                .exchange();
    }

    private WebTestClient.ResponseSpec feedUnfiltered(ServiceTokenService.IssuedToken consumer,
                                                       long after, int limit) {
        return webTestClient.get().uri(uriBuilder -> uriBuilder.path(EVENTS)
                        .queryParam("after", after)
                        .queryParam("limit", limit)
                        .build())
                .header(ServiceTokenGuard.HEADER, consumer.token())
                .exchange();
    }

    private WebTestClient.ResponseSpec feedByService(ServiceTokenService.IssuedToken consumer, long after,
                                                       String eventType, String service) {
        return webTestClient.get().uri(uriBuilder -> uriBuilder.path(EVENTS)
                        .queryParam("types", eventType)
                        .queryParam("after", after)
                        .queryParam("limit", 100)
                        .queryParam("service", service)
                        .build())
                .header(ServiceTokenGuard.HEADER, consumer.token())
                .exchange();
    }

    private long currentCursor(UUID tenantId) {
        Long cursor = transactionTemplate.execute(status -> {
            activate(tenantId);
            return ((Number) entityManager.createNativeQuery(
                            "SELECT COALESCE(MAX(seq), 0) FROM sdlc_event WHERE tenant_id = :tenantId")
                    .setParameter("tenantId", tenantId)
                    .getSingleResult()).longValue();
        });
        return cursor == null ? 0 : cursor;
    }

    private ServiceTokenService.IssuedToken feedToken(UUID tenantId, Set<String> scopes) {
        return serviceTokenService.create(tenantId, "feed-test-" + UUID.randomUUID(), scopes);
    }

    private double feedMetric(String name, UUID consumerId) {
        return meterRegistry.get(name)
                .tag("consumer_id", consumerId.toString())
                .gauge()
                .value();
    }

    private WebTestClient.ResponseSpec post(String body, String tenantId) {
        return webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, tenantId)
                .bodyValue(body)
                .exchange();
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    private static String event(String eventId, String marker) {
        return event(eventId, marker, "staging");
    }

    private static String event(String eventId, String marker, String environment) {
        return event(eventId, marker, "spec.approved", environment);
    }

    private static String event(String eventId, String marker, String eventType, String environment) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "2026-11-13T18:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "speclab", "instance": "speclab-test-1" },
                  "spec_ref": {
                    "ref": "SPEC-GP-PASSWD",
                    "version": 1,
                    "checksum": "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085"
                  },
                  "payload": {
                    "approved_by": "freigabe-test",
                    "marker": "%s",
                    "environment": "%s"
                  }
                }
                """.formatted(eventId, eventType, TRACE_ID, marker, environment);
    }

    private static String releaseEvent(String eventId, String service) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "release.deployed",
                  "occurred_at": "2026-12-19T08:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "github-actions", "instance": "deploy-test" },
                  "payload": {
                    "release_id": "%s@1.4.0",
                    "service": "%s",
                    "environment": "staging",
                    "commit_range": { "from": "%s", "to": "%s" },
                    "image_digest": "sha256:%s",
                    "merged_tasks": []
                  }
                }
                """.formatted(eventId, TRACE_ID, service, service, "a".repeat(40), "b".repeat(40), "c".repeat(64));
    }
}
