package de.papplic.ccr.incidents;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WS-23 T4 (Spec A-4): Alertmanager-Webhook legt je Alert ein sdlc-event/v1 an.
 *
 * <p>Wiederholungen derselben Meldung (gleicher fingerprint, status, startsAt) werden dedupliziert.
 * Jeder Test verwendet eigene Fingerprints, weil die Datenbank über alle Testklassen geteilt wird.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IncidentWebhookIntegrationTest extends BaseIntegrationTest {

    private static final String WEBHOOK = "/api/v1/incidents/webhook";
    private static final String STARTS_AT = "2026-11-13T10:00:00.123456789Z";
    private static final String ENDS_AT = "2026-11-13T10:07:32.987654321Z";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void two_firing_alerts_are_accepted_as_alert_firing() {
        String fpA = fingerprint();
        String fpB = fingerprint();

        post(payload("firing", alert("firing", fpA, "demo-api"), alert("firing", fpB, "backend-api")))
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accepted").isEqualTo(2)
                .jsonPath("$.duplicate").isEqualTo(0)
                .jsonPath("$.rejected").isEqualTo(0);

        assertThat(eventTypes(fpA)).containsExactly("alert.firing");
        assertThat(eventTypes(fpB)).containsExactly("alert.firing");
    }

    @Test
    void same_message_again_is_duplicate_and_adds_no_row() {
        String fpA = fingerprint();
        String fpB = fingerprint();
        String body = payload("firing", alert("firing", fpA, "demo-api"), alert("firing", fpB, "backend-api"));

        post(body).expectStatus().isOk()
                .expectBody().jsonPath("$.accepted").isEqualTo(2);

        post(body).expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accepted").isEqualTo(0)
                .jsonPath("$.duplicate").isEqualTo(2);

        assertThat(eventTypes(fpA)).hasSize(1);
        assertThat(eventTypes(fpB)).hasSize(1);
    }

    @Test
    void resolved_alert_is_stored_as_alert_resolved() {
        String fp = fingerprint();

        post(payload("resolved", alert("resolved", fp, "demo-api")))
                .expectStatus().isOk()
                .expectBody().jsonPath("$.accepted").isEqualTo(1);

        assertThat(eventTypes(fp)).containsExactly("alert.resolved");
        assertThat(occurredAt(fp)).isEqualTo(ENDS_AT);
        assertThat(payloadEndsAt(fp)).isEqualTo(ENDS_AT);
    }

    @Test
    void missing_or_wrong_service_token_is_401() {
        String body = payload("firing", alert("firing", fingerprint(), "demo-api"));

        webTestClient.post().uri(WEBHOOK)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isUnauthorized();

        webTestClient.post().uri(WEBHOOK)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "falsches-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void missing_tenant_header_is_400() {
        webTestClient.post().uri(WEBHOOK)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .bodyValue(payload("firing", alert("firing", fingerprint(), "demo-api")))
                .exchange()
                .expectStatus().isBadRequest();
    }

    // ---- Hilfsfunktionen ----------------------------------------------------

    private WebTestClient.ResponseSpec post(String body) {
        return webTestClient.post().uri(WEBHOOK)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange();
    }

    /** Alertmanager-Umschlag mit den gegebenen Alert-Objekten. */
    private static String payload(String status, String... alerts) {
        return """
                {"version": "4", "groupKey": "group-%s", "status": "%s",
                 "receiver": "bereitschaft-kritisch", "alerts": [%s]}
                """.formatted(UUID.randomUUID(), status, String.join(",", alerts));
    }

    private static String alert(String status, String fingerprint, String service) {
        String endsAt = "resolved".equals(status) ? ENDS_AT : "0001-01-01T00:00:00Z";
        return """
                {"status": "%s",
                 "labels": {"alertname": "SLO_nicht_erreichbar", "service": "%s",
                            "severity": "critical", "instance": "%s:8080", "kind": "burn"},
                 "annotations": {"summary": "Dienst %s antwortet nicht"},
                 "startsAt": "%s", "endsAt": "%s",
                 "generatorURL": "http://prometheus:9090/graph", "fingerprint": "%s"}
                """.formatted(status, service, service, service, STARTS_AT, endsAt, fingerprint);
    }

    /** Kleinbuchstaben-Hex wie der Fingerprint von Alertmanager. */
    private static String fingerprint() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    /** Ereignistypen aller gespeicherten Zeilen zu diesem Fingerprint (RLS-Mandant Papplic). */
    private List<String> eventTypes(String fingerprint) {
        return transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            @SuppressWarnings("unchecked")
            List<String> rows = entityManager.createNativeQuery(
                            "SELECT event_type FROM sdlc_event WHERE envelope -> 'payload' ->> 'fingerprint' = :fp "
                                    + "ORDER BY event_type")
                    .setParameter("fp", fingerprint)
                    .getResultList();
            return rows;
        });
    }

    private String occurredAt(String fingerprint) {
        return transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            return (String) entityManager.createNativeQuery(
                            "SELECT envelope ->> 'occurred_at' FROM sdlc_event "
                                    + "WHERE envelope -> 'payload' ->> 'fingerprint' = :fp")
                    .setParameter("fp", fingerprint)
                    .getSingleResult();
        });
    }

    private String payloadEndsAt(String fingerprint) {
        return transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            return (String) entityManager.createNativeQuery(
                            "SELECT envelope -> 'payload' ->> 'ends_at' FROM sdlc_event "
                                    + "WHERE envelope -> 'payload' ->> 'fingerprint' = :fp")
                    .setParameter("fp", fingerprint)
                    .getSingleResult();
        });
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }
}
