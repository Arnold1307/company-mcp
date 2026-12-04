package de.papplic.ccr.evidence;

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

/**
 * WS-06 A-3: Automatischer Nachweis-Bau bei Eingang eines gültigen {@code release.deployed}-Ereignisses.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "company-mcp.evidence.auto-build-on-deploy=true"
)
class EvidenceAutoBuildIntegrationTest extends BaseIntegrationTest {

    private static final String EVENTS = "/api/v1/events";
    private static final String RELEASES = "/api/v1/evidence/releases";
    private static final String AUTH = "Authorization";
    private static final String CHECKSUM = "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void releaseDeployedAutomaticallyBuildsRevision1AndNormalizesProdEnvironment() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String releaseId = "REL-AUTO-" + suffix;
        String specRef = "SPEC-AUTO-" + suffix;
        String taskRef = "TASK-AUTO-" + suffix;

        postEvent(envelope(UUID.randomUUID(), "spec.approved",
                "{\"ref\":\"%s\",\"version\":1,\"checksum\":\"%s\"}".formatted(specRef, CHECKSUM),
                """
                {"approved_by":"qa-lead","criteria":[{"id":"AK-1","text":"Auto-Build pruefen"}]}
                """)).expectStatus().isCreated();

        postEvent(envelope(UUID.randomUUID(), "task.done",
                "{\"ref\":\"%s\",\"version\":1,\"checksum\":\"%s\"}".formatted(specRef, CHECKSUM),
                """
                {"task_ref":"%s","commits":["c1-%s"],"merge_commit":"m1-%s"}
                """.formatted(taskRef, suffix, suffix))).expectStatus().isCreated();

        UUID deployEventId = UUID.randomUUID();
        String deployEnvelope = envelope(deployEventId, "release.deployed", null, """
                {"release_id":"%s","environment":"prod","commit_from":"aaaaaaa","commit_to":"bbbbbbb","tasks":["%s"]}
                """.formatted(releaseId, taskRef));

        postEvent(deployEnvelope).expectStatus().isCreated()
                .expectBody().jsonPath("$.status").isEqualTo("accepted");

        // Ohne manuellen :build-Aufruf liegt Revision 1 sofort bereit.
        String firstDocRaw = webTestClient.get().uri(RELEASES + "/{id}", releaseId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode firstDoc = objectMapper.readTree(firstDocRaw);
        assertThat(firstDoc.path("release").path("revision").asInt()).isEqualTo(1);
        assertThat(firstDoc.path("release").path("built_by").stringValue())
                .isEqualTo(EvidenceAutoBuildListener.AUTO_BUILT_BY);
        assertThat(firstDoc.path("release").path("environment").stringValue()).isEqualTo("production");
        String rev1Hash = firstDoc.path("integrity").path("hash").stringValue();

        // Duplikat desselben release.deployed-Ereignisses erzeugt keine zweite Revision (AK-4).
        postEvent(deployEnvelope).expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("duplicate");

        webTestClient.get().uri(RELEASES + "/{id}", releaseId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.release.revision").isEqualTo(1)
                .jsonPath("$.integrity.hash").isEqualTo(rev1Hash);

        // Ein expliziter manueller :build verkettet Revision 2 an den Hash von Revision 1.
        webTestClient.post().uri(RELEASES + "/{id}:build", releaseId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.release.revision").isEqualTo(2)
                .jsonPath("$.integrity.previous_hash").isEqualTo(rev1Hash);
    }

    @Test
    void incompleteReleaseDeployedEventIsStillAcceptedWithoutBreakingIngestion() {
        String releaseId = "REL-PARTIAL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String partialDeploy = envelope(UUID.randomUUID(), "release.deployed", null, """
                {"release_id":"%s","environment":"staging"}
                """.formatted(releaseId));

        postEvent(partialDeploy).expectStatus().isCreated()
                .expectBody().jsonPath("$.status").isEqualTo("accepted");

        webTestClient.get().uri(RELEASES + "/{id}", releaseId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void releaseDeployedWithContractCommitRangeAndMergedTasksBuildsEvidence() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String releaseId = "v1.0.9-" + suffix;
        String specRef = "SPEC-GP-" + suffix;
        String taskRef = "TASK-GP-" + suffix;
        String sharedTrace = UUID.randomUUID().toString().replace("-", "");

        postEvent("""
                {
                  "event_id": "%s",
                  "event_type": "spec.approved",
                  "occurred_at": "2026-12-02T10:00:00Z",
                  "trace_id": "%s",
                  "source": {"system": "speclab", "instance": "speclab-1"},
                  "spec_ref": {"ref": "%s", "version": 1, "checksum": "%s"},
                  "payload": {"approved_by": "qa-lead", "criteria": [{"id": "AK-1", "text": "Contract layout"}]}
                }
                """.formatted(UUID.randomUUID(), sharedTrace, specRef, CHECKSUM)).expectStatus().isCreated();

        postEvent("""
                {
                  "event_id": "%s",
                  "event_type": "task.done",
                  "occurred_at": "2026-12-02T10:01:00Z",
                  "trace_id": "%s",
                  "source": {"system": "actor", "instance": "actor-1"},
                  "spec_ref": {"ref": "%s", "version": 1, "checksum": "%s"},
                  "payload": {"task_ref": "%s", "commits": ["c1"], "merge_commit": "ddddddd"}
                }
                """.formatted(UUID.randomUUID(), sharedTrace, specRef, CHECKSUM, taskRef)).expectStatus().isCreated();

        postEvent("""
                {
                  "event_id": "%s",
                  "event_type": "release.deployed",
                  "occurred_at": "2026-12-02T10:05:00Z",
                  "trace_id": "%s",
                  "source": {"system": "golden-path", "instance": "golden-path-local"},
                  "payload": {
                    "release_id": "%s",
                    "environment": "staging",
                    "commit_range": {"from": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "to": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"},
                    "image_digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                    "merged_tasks": ["%s"]
                  }
                }
                """.formatted(UUID.randomUUID(), sharedTrace, releaseId, taskRef))
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.status").isEqualTo("accepted");

        webTestClient.get().uri(RELEASES + "/{id}", releaseId)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.release.environment").isEqualTo("staging")
                .jsonPath("$.release.commit_range.from").isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .jsonPath("$.release.commit_range.to").isEqualTo("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
                .jsonPath("$.specs[0].ref").isEqualTo(specRef);
    }

    private WebTestClient.ResponseSpec postEvent(String body) {
        return webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange();
    }

    private static String envelope(UUID eventId, String eventType, String specRefJson, String payloadJson) {
        String spec = specRefJson == null ? "" : ", \"spec_ref\": " + specRefJson;
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "2026-11-26T17:00:00Z",
                  "trace_id": "%s",
                  "source": { "system": "github-actions", "instance": "deploy-test" }%s,
                  "payload": %s
                }
                """.formatted(eventId, eventType, UUID.randomUUID().toString().replace("-", ""), spec, payloadJson);
    }
}
