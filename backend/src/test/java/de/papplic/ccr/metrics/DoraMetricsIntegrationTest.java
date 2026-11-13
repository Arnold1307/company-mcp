package de.papplic.ccr.metrics;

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

import java.util.UUID;

/**
 * WS-22 T8 / WS-07 K-1, K-8-Vorarbeit: DORA-Kennzahlen aus dem Ereignisspeicher (Spec A-7).
 *
 * <p>Jeder Test nutzt ein eigenes Jahr als Zeitfenster und eigene Spec-Kennungen, weil die
 * Datenbank über alle Testklassen geteilt wird.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DoraMetricsIntegrationTest extends BaseIntegrationTest {

    private static final String DORA = "/api/v1/metrics/dora";
    private static final String EVENTS = "/api/v1/events";
    private static final String AUTH = "Authorization";
    private static final String CHECKSUM = "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void two_deploys_and_one_rollback_on_different_days_give_frequency_and_failure_rate_half() {
        post(envelope("release.deployed", "2090-03-01T09:00:00Z", null, deployPayload("R2090-A")));
        post(envelope("release.deployed", "2090-03-02T09:00:00Z", null, deployPayload("R2090-B")));
        post(envelope("release.rolled_back", "2090-03-02T10:00:00Z", null, """
                {"release_id": "R2090-B", "environment": "staging",
                 "from_version": "v2", "to_version": "v1", "reason": "health_check_failed"}
                """));

        get("2090-03-01", "2090-03-02", TestSeeds.ALICE_TOKEN)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.deploymentFrequency.total").isEqualTo(2)
                .jsonPath("$.deploymentFrequency.perDay.length()").isEqualTo(2)
                .jsonPath("$.deploymentFrequency.perDay[0].date").isEqualTo("2090-03-01")
                .jsonPath("$.deploymentFrequency.perDay[0].count").isEqualTo(1)
                .jsonPath("$.deploymentFrequency.perDay[1].date").isEqualTo("2090-03-02")
                .jsonPath("$.deploymentFrequency.perDay[1].count").isEqualTo(1)
                .jsonPath("$.changeFailure.deployed").isEqualTo(2)
                .jsonPath("$.changeFailure.rolledBack").isEqualTo(1)
                .jsonPath("$.changeFailure.rate").isEqualTo(0.5);
    }

    @Test
    void lead_time_is_measured_from_spec_approval_to_first_deploy_with_same_ref_and_version() {
        String ref = "SPEC-DORA-" + randomHex(8);
        post(envelope("spec.approved", "2090-03-10T08:00:00Z", specRef(ref, 1), """
                {"approved_by": "freigabe-test"}
                """));
        post(envelope("release.deployed", "2090-03-10T13:30:00Z", specRef(ref, 1), deployPayload("R2090-LT")));

        get("2090-03-10", "2090-03-10", TestSeeds.ALICE_TOKEN)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.leadTime.measured").isEqualTo(1)
                .jsonPath("$.leadTime.notMeasurable").isEqualTo(0)
                .jsonPath("$.leadTime.medianHours").isEqualTo(5.5);
    }

    @Test
    void spec_without_deploy_is_not_measurable_and_not_zero() {
        String ref = "SPEC-DORA-" + randomHex(8);
        post(envelope("spec.approved", "2091-03-10T08:00:00Z", specRef(ref, 1), """
                {"approved_by": "freigabe-test"}
                """));

        get("2091-03-10", "2091-03-10", TestSeeds.ALICE_TOKEN)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.leadTime.measured").isEqualTo(0)
                .jsonPath("$.leadTime.notMeasurable").isEqualTo(1)
                .jsonPath("$.leadTime.medianHours").isEmpty()
                .jsonPath("$.changeFailure.deployed").isEqualTo(0)
                .jsonPath("$.changeFailure.rate").isEmpty();
    }

    @Test
    void events_of_another_tenant_do_not_flow_into_the_metrics() {
        UUID otherTenant = createTenant();
        post(envelope("release.deployed", "2092-03-01T09:00:00Z", null, deployPayload("R2092-OWN")));
        postFor(otherTenant, envelope("release.deployed", "2092-03-01T09:00:00Z", null, deployPayload("R2092-F1")));
        postFor(otherTenant, envelope("release.deployed", "2092-03-01T11:00:00Z", null, deployPayload("R2092-F2")));
        postFor(otherTenant, envelope("release.deployed", "2092-03-01T12:00:00Z", null, deployPayload("R2092-F3")));
        postFor(otherTenant, envelope("release.rolled_back", "2092-03-01T13:00:00Z", null, """
                {"release_id": "R2092-F3", "environment": "staging",
                 "from_version": "v2", "to_version": "v1", "reason": "health_check_failed"}
                """));

        get("2092-03-01", "2092-03-01", TestSeeds.ALICE_TOKEN)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.deploymentFrequency.total").isEqualTo(1)
                .jsonPath("$.changeFailure.deployed").isEqualTo(1)
                .jsonPath("$.changeFailure.rolledBack").isEqualTo(0)
                .jsonPath("$.changeFailure.rate").isEqualTo(0.0);
    }

    @Test
    void carol_without_role_is_forbidden_and_anonymous_is_unauthorized() {
        get("2093-03-01", "2093-03-01", TestSeeds.CAROL_TOKEN).expectStatus().isForbidden();

        webTestClient.get().uri(DORA + "?from=2093-03-01&to=2093-03-01")
                .exchange().expectStatus().isUnauthorized();
    }

    // ---- Hilfsfunktionen ----------------------------------------------------

    private org.springframework.test.web.reactive.server.WebTestClient.ResponseSpec get(
            String from, String to, String token) {
        return webTestClient.get().uri(DORA + "?from={from}&to={to}", from, to)
                .header(AUTH, "Bearer " + token)
                .exchange();
    }

    private void post(String body) {
        postFor(TestSeeds.TENANT_PAPPLIC, body);
    }

    private void postFor(UUID tenantId, String body) {
        webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, tenantId.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated();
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

    private static String deployPayload(String releaseId) {
        return """
                {"release_id": "%s", "environment": "staging",
                 "commit_range": {"from": "3a7d1e0f5b2c4d6e8f9a0b1c2d3e4f5a6b7c8d9e",
                                  "to": "9f2c4a1b7e3d5f60a1b2c3d4e5f60718293a4b5c"},
                 "image_digest": "sha256:a3f1c2d4e5b6a7980c1d2e3f4a5b6c7d8e9f0a1b2c3d4e5f6a7b8c9d0e1f2a3b",
                 "merged_tasks": ["TASK-101"]}
                """.formatted(releaseId);
    }

    private static String specRef(String ref, int version) {
        return """
                {"ref": "%s", "version": %d, "checksum": "%s"}""".formatted(ref, version, CHECKSUM);
    }

    private static String envelope(String eventType, String occurredAt, String specRefJson, String payloadJson) {
        String spec = specRefJson == null ? "" : ", \"spec_ref\": " + specRefJson;
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "%s",
                  "trace_id": "%s",
                  "source": { "system": "speclab", "instance": "speclab-test-1" }%s,
                  "payload": %s
                }
                """.formatted(UUID.randomUUID(), eventType, occurredAt,
                UUID.randomUUID().toString().replace("-", ""), spec, payloadJson);
    }

    private static String randomHex(int length) {
        return UUID.randomUUID().toString().replace("-", "").substring(0, length).toUpperCase();
    }
}
