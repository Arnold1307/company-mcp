package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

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
        return """
                {
                  "event_id": "%s",
                  "event_type": "spec.approved",
                  "occurred_at": "2026-11-13T18:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "speclab", "instance": "speclab-test-1" },
                  "spec_ref": {
                    "ref": "SPEC-GP-PASSWD",
                    "version": 1,
                    "checksum": "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085"
                  },
                  "payload": { "approved_by": "freigabe-test", "marker": "%s" }
                }
                """.formatted(eventId, TRACE_ID, marker);
    }
}
