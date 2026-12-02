package de.papplic.ccr.eval;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegressionTriggerIntegrationTest extends BaseIntegrationTest {

    private static final String EVENTS = "/api/v1/events";
    private static final String REGRESSIONS = "/api/v1/regressions";
    private static final String AUTH = "Authorization";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void modelChangedAndSkillPublishRequestedAutomaticallyPersistRegressionRunsIdempotently() {
        UUID modelEventId = UUID.randomUUID();
        String modelChangedEnvelope = envelope(modelEventId, "model.changed", """
                {
                  "tenant_id": "%s",
                  "alias": "default-chat",
                  "data_classification": "internal",
                  "old_model_id": "gpt-4o-mini",
                  "new_model_id": "claude-sonnet-4"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC));

        postEvent(modelChangedEnvelope).expectStatus().isCreated()
                .expectBody().jsonPath("$.status").isEqualTo("accepted");
        // Duplikat desselben Ereignisses erzeugt keinen zweiten Regressionslauf.
        postEvent(modelChangedEnvelope).expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("duplicate");

        UUID skillEventId = UUID.randomUUID();
        String skillPublishEnvelope = envelope(skillEventId, "skill.publish_requested", """
                {
                  "tenant_id": "%s",
                  "submission_id": "%s",
                  "submission_key": "SUB-REG-%s",
                  "skill_name": "adr-reviewer",
                  "proposed_version": "2.1.0",
                  "author_id": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC, UUID.randomUUID(),
                skillEventId.toString().substring(0, 6), TestSeeds.USER_ALICE));

        postEvent(skillPublishEnvelope).expectStatus().isCreated()
                .expectBody().jsonPath("$.status").isEqualTo("accepted");

        String listRaw = webTestClient.get().uri(REGRESSIONS)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode list = objectMapper.readTree(listRaw);
        assertThat(list.isArray()).isTrue();
        assertThat(list).anySatisfy(item -> {
            assertThat(item.path("triggerEventId").stringValue()).isEqualTo(modelEventId.toString());
            assertThat(item.path("triggerEventType").stringValue()).isEqualTo("model.changed");
            assertThat(item.path("targetRef").stringValue()).isEqualTo("default-chat:gpt-4o-mini->claude-sonnet-4");
            assertThat(item.path("status").stringValue()).isEqualTo("PASSED");
        });
        assertThat(list).anySatisfy(item -> {
            assertThat(item.path("triggerEventId").stringValue()).isEqualTo(skillEventId.toString());
            assertThat(item.path("triggerEventType").stringValue()).isEqualTo("skill.publish_requested");
            assertThat(item.path("targetRef").stringValue()).isEqualTo("adr-reviewer@2.1.0");
            assertThat(item.path("status").stringValue()).isEqualTo("PASSED");
        });
        long matchingModelRuns = 0;
        for (JsonNode item : list) {
            if (modelEventId.toString().equals(item.path("triggerEventId").stringValue())) {
                matchingModelRuns++;
            }
        }
        assertThat(matchingModelRuns).isEqualTo(1);
    }

    @Test
    void enforcesDropThresholdCostLimitAndAdminCuratorOverride() {
        String failedDropRaw = webTestClient.post().uri(REGRESSIONS)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "triggerEventType": "manual",
                          "targetRef": "skill-a@1.1.0",
                          "baselinePassRate": 0.95,
                          "candidatePassRate": 0.90,
                          "estimatedCostEur": 4.50
                        }
                        """)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode failedDrop = objectMapper.readTree(failedDropRaw);
        assertThat(failedDrop.path("status").stringValue()).isEqualTo("FAILED_DROP");
        String runId = failedDrop.path("id").stringValue();

        // Carol ohne Curator-/Admin-Rolle darf nicht übersteuern.
        webTestClient.post().uri(REGRESSIONS + "/{id}/override", runId)
                .header(AUTH, "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"reason": "Unberechtigt"}
                        """)
                .exchange()
                .expectStatus().isForbidden();

        // Alice (ADMIN) darf mit Begründung übersteuern.
        webTestClient.post().uri(REGRESSIONS + "/{id}/override", runId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {"reason": "Geplanter Benchmark-Umbau"}
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("OVERRIDDEN")
                .jsonPath("$.overrideReason").isEqualTo("Geplanter Benchmark-Umbau");

        // Kostenlimit > 20 EUR schlägt fehl.
        webTestClient.post().uri(REGRESSIONS)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "triggerEventType": "manual",
                          "targetRef": "skill-expensive@1.0.0",
                          "baselinePassRate": 0.95,
                          "candidatePassRate": 0.95,
                          "estimatedCostEur": 25.00
                        }
                        """)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.status").isEqualTo("FAILED_COST_LIMIT");
    }

    private WebTestClient.ResponseSpec postEvent(String body) {
        return webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange();
    }

    private static String envelope(UUID eventId, String eventType, String payloadJson) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "2026-12-01T12:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "company-mcp", "instance": "test-suite" },
                  "payload": %s
                }
                """.formatted(eventId, eventType, UUID.randomUUID().toString().replace("-", ""), payloadJson);
    }
}
