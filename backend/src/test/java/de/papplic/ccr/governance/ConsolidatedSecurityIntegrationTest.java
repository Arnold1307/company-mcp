package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConsolidatedSecurityIntegrationTest extends BaseIntegrationTest {

    private static final String SERVICE_TOKEN = "test-service-token";
    private static final UUID CATEGORY_BACKEND = UUID.fromString("33333333-0000-4000-8000-000000000401");
    private static final UUID SEEDED_SUBMISSION_ID = UUID.fromString("88888888-0000-4000-8000-000000000901");

    @Autowired
    private WebTestClient client;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void unauthenticatedRequestsToProtectedEndpointsReturn401() {
        List<String> paths = List.of(
                "/api/v1/skills",
                "/api/v1/my-skills",
                "/api/v1/submissions",
                "/api/v1/submissions/" + SEEDED_SUBMISSION_ID + "/events",
                "/api/v1/admin/settings/ai",
                "/api/v1/governance/audit",
                "/api/v1/rule-proposals"
        );
        for (String path : paths) {
            client.get().uri(path)
                    .exchange()
                    .expectStatus().isUnauthorized();
        }
    }

    @Test
    void viewerIsForbiddenFromPrivilegedGovernanceAndAdminActions() {
        client.post().uri("/api/v1/skills")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "categoryId", CATEGORY_BACKEND.toString(),
                        "name", "viewer-forbidden-skill",
                        "title", "Forbidden",
                        "description", "Viewer should not create skills",
                        "contentMarkdown", "# Forbidden"
                ))
                .exchange()
                .expectStatus().isForbidden();

        client.post().uri("/api/v1/submissions/" + SEEDED_SUBMISSION_ID + "/eval-attestation")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("datasetVersion", "eval-v1", "passed", true))
                .exchange()
                .expectStatus().isForbidden();

        client.post().uri("/api/v1/submissions/" + SEEDED_SUBMISSION_ID + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        client.get().uri("/api/v1/admin/settings/ai")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        client.put().uri("/api/v1/admin/settings/ai/routes/DRAFT")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("purpose", "DRAFT", "provider", "script", "model", "draft-demo"))
                .exchange()
                .expectStatus().isForbidden();

        client.post().uri("/api/v1/teams")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("name", "Forbidden Team"))
                .exchange()
                .expectStatus().isForbidden();

        client.get().uri("/api/v1/governance/audit")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void personalSkillsAreIsolatedPerUserAndSupportRollbackAndZipExport() throws Exception {
        byte[] createdBytes = client.post().uri("/api/v1/my-skills")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "name", "Bob Private Checklist",
                        "description", "Privater Skill nur für Bob mit mindestens zehn Zeichen.",
                        "triggerContext", "Backend Review",
                        "contentMarkdown", "# Version 1\n- Initial"
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        String skillId = json.readTree(createdBytes).get("id").asText();

        // Alice (even as Admin) cannot access Bob's personal skill
        client.get().uri("/api/v1/my-skills/" + skillId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        client.delete().uri("/api/v1/my-skills/" + skillId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        // Bob updates to v2, then activates v1
        client.put().uri("/api/v1/my-skills/" + skillId)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "name", "Bob Private Checklist v2",
                        "description", "Aktualisierte Beschreibung mit mehr als zehn Zeichen.",
                        "triggerContext", "Backend Review v2",
                        "contentMarkdown", "# Version 2\n- Updated"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.latestVersionNumber").isEqualTo(2);

        client.post().uri("/api/v1/my-skills/" + skillId + "/versions/1/activate")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.activeVersionNumber").isEqualTo(1)
                .jsonPath("$.name").isEqualTo("Bob Private Checklist");

        byte[] zip = client.get().uri("/api/v1/my-skills/" + skillId + "/export-zip")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        assertThat(zip).isNotNull();
        assertThat(zip.length).isGreaterThan(20);
        assertThat(zip[0]).isEqualTo((byte) 'P');
        assertThat(zip[1]).isEqualTo((byte) 'K');

        client.delete().uri("/api/v1/my-skills/" + skillId)
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNoContent();
    }

    @Test
    void ruleProposalIdempotencyOptimisticLockAndDismissValidation() throws Exception {
        String sourceId = "sec-rule-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> payload = Map.of(
                "sourceSystem", "sdlc-analyzer",
                "sourceId", sourceId,
                "rule_id", sourceId,
                "title", "Enforce Parameterized Queries",
                "summary", "Keine String-Konkatenation in SQL-Abfragen verwenden.",
                "contentMarkdown", "# SQL Safety\nImmer Prepared Statements nutzen.",
                "suggestedSlug", sourceId
        );

        byte[] first = client.post().uri("/api/v1/rule-proposals")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode firstNode = json.readTree(first).get(0);
        String proposalId = firstNode.get("id").asText();

        // Idempotent re-ingest returns same proposal id
        byte[] second = client.post().uri("/api/v1/rule-proposals")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(payload)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode secondNode = json.readTree(second).get(0);
        assertThat(secondNode.get("id").asText()).isEqualTo(proposalId);
        long currentVersion = secondNode.get("version").asLong();

        // Blank dismiss reason -> 400
        client.post().uri("/api/v1/rule-proposals/" + proposalId + "/dismiss")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reason", "   ", "expectedVersion", currentVersion))
                .exchange()
                .expectStatus().isBadRequest();

        // Stale version -> 409 Conflict
        client.post().uri("/api/v1/rule-proposals/" + proposalId + "/dismiss")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reason", "Zu spät", "expectedVersion", currentVersion + 99))
                .exchange()
                .expectStatus().isEqualTo(409);

        // Valid dismiss -> DISMISSED
        client.post().uri("/api/v1/rule-proposals/" + proposalId + "/dismiss")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reason", "Bereits durch bestehende Regel abgedeckt", "expectedVersion", currentVersion))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.state").isEqualTo("DISMISSED")
                .jsonPath("$.dismissedReason").isEqualTo("Bereits durch bestehende Regel abgedeckt");

        // Accepting an already DISMISSED proposal -> 409 Conflict
        client.post().uri("/api/v1/rule-proposals/" + proposalId + "/accept")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("slug", sourceId))
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void negativeInputsForDiscoverEvalAndSseReturnExpectedErrors() {
        // SSRF / invalid repo name -> 400
        client.post().uri("/api/v1/discover/repos")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "fullName", "http://169.254.169.254/latest/meta-data",
                        "displayName", "Bad Repo"
                ))
                .exchange()
                .expectStatus().isBadRequest();

        // Unapproved eval model -> 400
        client.post().uri("/api/v1/evals/run")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "skills", List.of(Map.of("label", "V1", "markdown", "# Rule")),
                        "models", List.of(Map.of("provider", "OPENAI", "model", "unapproved-model", "label", "Bad")),
                        "cases", List.of(Map.of("name", "C1", "prompt", "Test"))
                ))
                .exchange()
                .expectStatus().isBadRequest();

        // Non-existent submission SSE -> 404
        client.get().uri("/api/v1/submissions/" + UUID.randomUUID() + "/events")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }
}
