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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WS-10 (AK-1 bis AK-3): End-to-End-Integration für {@code incident.closed}, Spec-Kandidatenermittlung,
 * {@code OPEN}-Regelvorschlag und Idempotenz gegen PostgreSQL mit {@code FORCE ROW LEVEL SECURITY}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IncidentClosedIntegrationTest extends BaseIntegrationTest {

    private static final String CLOSED_ENDPOINT = "/api/v1/incidents/closed";
    private static final String INCIDENTS_ENDPOINT = "/api/v1/incidents";
    private static final String EVENTS_ENDPOINT = "/api/v1/events";
    private static final String RELEASES_ENDPOINT = "/api/v1/evidence/releases";
    private static final String CHECKSUM = "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void closedIncidentCreatesSingleOpenProposalResolvesSpecCandidatesAndIsIdempotent() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String releaseId = "v1.0-" + suffix;
        String specRef = "SPEC-INC-" + suffix;
        String taskRef = "TASK-INC-" + suffix;
        String incidentId = "INC-" + suffix;

        // 1. Seed release evidence so incident.closed without spec_ref can find a candidate spec (AK-2).
        postEvent(envelope("spec.approved", "{\"ref\":\"%s\",\"version\":2,\"checksum\":\"%s\"}".formatted(specRef, CHECKSUM),
                """
                {"approved_by":"qa-lead","criteria":[{"id":"AK-1","text":"Idempotenz"}]}
                """));
        postEvent(envelope("task.done", "{\"ref\":\"%s\",\"version\":2,\"checksum\":\"%s\"}".formatted(specRef, CHECKSUM),
                """
                {"task_ref":"%s","commits":["c1"],"merge_commit":"m-%s"}
                """.formatted(taskRef, suffix)));
        postEvent(envelope("release.deployed", null,
                """
                {"release_id":"%s","environment":"staging","commit_from":"aaaaaaa","commit_to":"bbbbbbb","tasks":["%s"]}
                """.formatted(releaseId, taskRef)));

        webTestClient.post().uri(RELEASES_ENDPOINT + "/{id}:build", releaseId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isCreated();

        // 2. Post incident.closed WITHOUT explicit spec_ref (AK-1, AK-2).
        String incidentBody = """
                {
                  "incident_id": "%s",
                  "severity": "P2",
                  "summary": "Doppelte Buchung bei Timeout-Retry",
                  "ursache": "Fehlender Idempotenzschlüssel am Zahlungs-Webhook",
                  "lehren": ["Idempotenz-Header je Webhook-Event erzwingen"],
                  "betroffener_dienst": "speclab",
                  "release_id": "%s",
                  "occurred_at": "2026-12-02T10:15:00Z"
                }
                """.formatted(incidentId, releaseId);

        webTestClient.post().uri(CLOSED_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(incidentBody)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.status").isEqualTo("accepted")
                .jsonPath("$.incident_id").isEqualTo(incidentId);

        // 3. Re-delivering the identical incident is a duplicate without creating a second proposal (AK-3).
        webTestClient.post().uri(CLOSED_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(incidentBody)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("duplicate");

        String listJson = webTestClient.get().uri(INCIDENTS_ENDPOINT)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();

        JsonNode found = null;
        for (JsonNode item : objectMapper.readTree(listJson)) {
            if (incidentId.equals(item.path("incidentId").stringValue())) {
                found = item;
                break;
            }
        }
        assertThat(found).isNotNull();
        assertThat(found.path("confirmedSpecRef").isNull()).isTrue();
        assertThat(found.path("ruleProposalId").stringValue()).isNotBlank();
        assertThat(found.path("specCandidates").toString()).contains(specRef);
        assertThat(countProposalsForIncident(incidentId)).isEqualTo(1L);

        // 4. Unprivileged user gets 403 on confirm-spec; ADMIN confirms candidate explicitly.
        webTestClient.post().uri(INCIDENTS_ENDPOINT + "/{id}/confirm-spec", incidentId)
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"specRef\":\"" + specRef + "\"}")
                .exchange()
                .expectStatus().isForbidden();

        webTestClient.post().uri(INCIDENTS_ENDPOINT + "/{id}/confirm-spec", incidentId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"specRef\":\"" + specRef + "\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.confirmedSpecRef").isEqualTo(specRef)
                .jsonPath("$.confirmedBy").isEqualTo("alice");

        // 5. RLS isolation: a foreign tenant does not see Papplic's incident record.
        assertThat(countIncidentsInTenant(UUID.randomUUID(), incidentId)).isZero();
    }

    @Test
    void rejectsUnauthorizedOrInvalidClosedIncidentPayloads() {
        webTestClient.post().uri(CLOSED_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue("{}")
                .exchange()
                .expectStatus().isUnauthorized();

        webTestClient.post().uri(CLOSED_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue("{\"incident_id\":\"INC-BAD\",\"severity\":\"P2\"}")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.reason").isEqualTo("SCHEMA_INVALID");
    }

    private long countProposalsForIncident(String incidentId) {
        String sourceId = "incident-" + incidentId.toLowerCase();
        return transactionTemplate.execute(status -> {
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                    .setParameter("id", TestSeeds.TENANT_PAPPLIC.toString())
                    .getSingleResult();
            Number count = (Number) entityManager.createNativeQuery(
                            "SELECT COUNT(*) FROM rule_proposal WHERE source_system = 'incident.closed' AND source_id = :sid")
                    .setParameter("sid", sourceId)
                    .getSingleResult();
            return count.longValue();
        });
    }

    private long countIncidentsInTenant(UUID tenantId, String incidentId) {
        return transactionTemplate.execute(status -> {
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                    .setParameter("id", tenantId.toString())
                    .getSingleResult();
            Number count = (Number) entityManager.createNativeQuery(
                            "SELECT COUNT(*) FROM tpr_incident_record WHERE incident_id = :iid")
                    .setParameter("iid", incidentId)
                    .getSingleResult();
            return count.longValue();
        });
    }

    private void postEvent(String body) {
        webTestClient.post().uri(EVENTS_ENDPOINT)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated();
    }

    private static String envelope(String eventType, String specRefJson, String payloadJson) {
        String spec = specRefJson == null ? "" : ", \"spec_ref\": " + specRefJson;
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "2026-12-02T10:00:00Z",
                  "trace_id": "%s",
                  "source": {"system": "speclab", "instance": "speclab-test"}%s,
                  "payload": %s
                }
                """.formatted(UUID.randomUUID(), eventType, UUID.randomUUID().toString().replace("-", ""), spec, payloadJson);
    }
}
