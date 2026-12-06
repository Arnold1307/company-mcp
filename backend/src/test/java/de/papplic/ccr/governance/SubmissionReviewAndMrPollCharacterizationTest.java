package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.MergeRequestInfo;
import de.papplic.ccr.governance.GovernanceModels.NewMergeRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins review comments on submissions (HTTP) and the scheduled merge-request status poll,
 * so both can move out of {@code SubmissionService} without a change in behaviour.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubmissionReviewAndMrPollCharacterizationTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;
    private static final UUID SCOPE_COMPANY_PAPPLIC = UUID.fromString("22222222-0000-4000-8000-000000000301");

    @Autowired
    private WebTestClient client;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TenantTx tenantTx;

    @Autowired
    private MergeRequestGateway mrGateway;

    @Autowired
    private MrStatusPoller poller;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void reviewCommentsCanBeAddedListedAndResolved() {
        String submissionId = createDraftSubmission();

        JsonNode created = json.readTree(client.post().uri("/api/v1/submissions/" + submissionId + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("path", "  SKILL.md ", "line", 3, "text", "  Bitte präzisieren. "))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody());

        assertThat(created.path("submissionId").asText()).isEqualTo(submissionId);
        assertThat(created.path("userId").asText()).isEqualTo(TestSeeds.USER_ALICE.toString());
        assertThat(created.path("userDisplayName").asText()).isNotBlank();
        assertThat(created.path("path").asText()).isEqualTo("SKILL.md");
        assertThat(created.path("line").asInt()).isEqualTo(3);
        assertThat(created.path("text").asText()).isEqualTo("Bitte präzisieren.");
        assertThat(created.path("resolved").asBoolean()).isFalse();
        String commentId = created.path("id").asText();

        client.post().uri("/api/v1/submissions/" + submissionId + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("path", "CHANGELOG.md", "text", "ok"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.line").doesNotExist();

        client.post().uri("/api/v1/submissions/" + submissionId + "/comments/" + commentId + "/resolve")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        client.get().uri("/api/v1/submissions/" + submissionId + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2)
                .jsonPath("$[0].id").isEqualTo(commentId)
                .jsonPath("$[0].resolved").isEqualTo(true)
                .jsonPath("$[1].path").isEqualTo("CHANGELOG.md")
                .jsonPath("$[1].resolved").isEqualTo(false);
    }

    @Test
    void unknownSubmissionOrCommentIs404() {
        String submissionId = createDraftSubmission();

        client.post().uri("/api/v1/submissions/" + UUID.randomUUID() + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("path", "SKILL.md", "text", "x"))
                .exchange()
                .expectStatus().isNotFound();

        client.post().uri("/api/v1/submissions/" + submissionId + "/comments/" + UUID.randomUUID() + "/resolve")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void blankCommentTextIs400() {
        String submissionId = createDraftSubmission();

        client.post().uri("/api/v1/submissions/" + submissionId + "/comments")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("path", "SKILL.md", "text", " "))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void pollerCopiesMergeRequestStatusOntoOpenSubmissions() {
        String projectPath = "it-group/skills-" + UUID.randomUUID().toString().substring(0, 8);
        MergeRequestInfo open = mrGateway.open(new NewMergeRequest(projectPath, "branch", "t", "d",
                "skill", Map.of(), TestSeeds.USER_BOB, "Bob"));
        MergeRequestInfo unknownToGateway = new MergeRequestInfo(projectPath, "b2", open.iid() + 100_000, "", "OPENED");

        UUID tracked = UUID.fromString(createDraftSubmission());
        UUID untracked = UUID.fromString(createDraftSubmission());
        UUID finished = UUID.fromString(createDraftSubmission());
        attachMr(tracked, projectPath, open.iid(), "IN_REVIEW");
        attachMr(untracked, projectPath, unknownToGateway.iid(), "CHECKING");
        attachMr(finished, projectPath, open.iid(), "MERGED");

        poller.pollAllTenants();

        Map<String, Object> trackedRow = row(tracked);
        assertThat(trackedRow.get("mr_state")).isEqualTo("OPENED");
        assertThat(trackedRow.get("pipeline_status")).isEqualTo("RUNNING");
        assertThat(trackedRow.get("mr_checked_at")).isNotNull();

        // Gateway knows nothing about this iid: row stays as it was.
        Map<String, Object> untrackedRow = row(untracked);
        assertThat(untrackedRow.get("mr_state")).isEqualTo("seed");
        assertThat(untrackedRow.get("mr_checked_at")).isNull();

        // Submissions in a final state are not polled.
        Map<String, Object> finishedRow = row(finished);
        assertThat(finishedRow.get("mr_state")).isEqualTo("seed");
        assertThat(finishedRow.get("mr_checked_at")).isNull();
    }

    private String createDraftSubmission() {
        String slug = "it-char-" + UUID.randomUUID().toString().substring(0, 8);
        String skillMd = """
                ---
                name: %s
                description: "Charakterisierungstest fuer Kommentare und MR-Status."
                license: MIT
                ---

                # %s
                """.formatted(slug, slug);
        byte[] body = client.post().uri("/api/v1/submissions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "kind", "NEW",
                        "skillName", slug,
                        "targetScopeId", SCOPE_COMPANY_PAPPLIC.toString(),
                        "proposedVersion", "1.0.0",
                        "files", Map.of("SKILL.md", skillMd)))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        return json.readTree(body).get("id").asText();
    }

    private void attachMr(UUID submissionId, String projectPath, int iid, String state) {
        tenantTx.runVoid(TENANT, () -> jdbc.sql("""
                        update submission
                        set mr_project_path = ?, mr_iid = ?, mr_state = 'seed', pipeline_status = null,
                            mr_checked_at = null, state = ?
                        where id = ?""")
                .params(projectPath, iid, state, submissionId)
                .update());
    }

    private Map<String, Object> row(UUID submissionId) {
        return tenantTx.run(TENANT, () -> jdbc.sql(
                        "select mr_state, pipeline_status, mr_checked_at from submission where id = ?")
                .param(submissionId)
                .query().singleRow());
    }
}
