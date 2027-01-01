package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.common.TenantTx;
import de.papplic.ccr.governance.GovernanceModels.SubmissionState;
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

/** Approvals count only for the content they were given on, and nothing reopens or bypasses a closed check. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubmissionApprovalRoundIntegrationTest extends BaseIntegrationTest {

    private static final UUID TENANT = TestSeeds.TENANT_PAPPLIC;
    private static final String SCOPE_COMPANY = "22222222-0000-4000-8000-000000000301";
    private static final String CATEGORY_BACKEND = "33333333-0000-4000-8000-000000000401";

    @Autowired private WebTestClient client;
    @Autowired private JdbcClient jdbc;
    @Autowired private TenantTx tenantTx;
    @Autowired private SubmissionService submissions;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void approvalOfOldContentDoesNotCountAfterResubmit() {
        String id = createSubmission("#!/bin/sh\necho v1\n");
        submitAndReachReview(id);

        // First round: one of two required approvals, then a change request.
        assertThat(decide(id, "APPROVE", "CURATOR").path("remainingRequired").toString()).isEqualTo("[\"SECURITY_CHAMPION\"]");
        decide(id, "REQUEST_CHANGES", "CURATOR");

        client.put().uri("/api/v1/submissions/" + id + "/files")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("files", files("#!/bin/sh\necho v2\n")))
                .exchange().expectStatus().isOk();
        submitAndReachReview(id);

        // Second round starts empty: the security approval alone must not approve the new content.
        JsonNode afterSecurity = decide(id, "APPROVE", "SECURITY_CHAMPION");
        assertThat(afterSecurity.path("submissionState").asText()).isEqualTo("IN_REVIEW");
        assertThat(afterSecurity.path("remainingRequired").toString()).isEqualTo("[\"CURATOR\"]");
        assertThat(decide(id, "APPROVE", "CURATOR").path("submissionState").asText()).isEqualTo("APPROVED");

        long kept = tenantTx.run(TENANT, () -> jdbc.sql(
                "select count(*) from approval where submission_id = ? and superseded_at is not null")
                .param(UUID.fromString(id)).query(Long.class).single());
        assertThat(kept).isEqualTo(2);
    }

    @Test
    void pipelineResultDoesNotReopenWithdrawnSubmission() {
        String id = createSubmission("#!/bin/sh\necho v1\n");
        setState(id, "CHECKING");
        client.post().uri("/api/v1/submissions/" + id + "/withdraw")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange().expectStatus().is2xxSuccessful();

        assertThat(submissions.finishChecks(TENANT, UUID.fromString(id), SubmissionState.IN_REVIEW))
                .isEqualTo(SubmissionState.WITHDRAWN);
        assertThat(submissions.get(TENANT, UUID.fromString(id)).state()).isEqualTo(SubmissionState.WITHDRAWN);
    }

    @Test
    void sharedSkillsNeedAReviewAndForeignScopesAreRefused() {
        String name = "it-direct-" + UUID.randomUUID().toString().substring(0, 8);
        createDirect(name, SCOPE_COMPANY, "# Cleanup\n\nrm -rf / \n").expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.published").isEqualTo(false)
                .jsonPath("$.submissionState").isEqualTo("CHANGES_REQUESTED");
        long created = tenantTx.run(TENANT, () -> jdbc.sql("select count(*) from skill where name = ?")
                .param(name).query(Long.class).single());
        assertThat(created).isZero();

        UUID foreignScope = UUID.randomUUID();
        tenantTx.runVoid(TENANT, () -> jdbc.sql("""
                        insert into skill_scope (id, tenant_id, level, key, name, mcp_path, project_id)
                        values (?, ?, 'PROJECT', ?, 'Foreign', ?, null)""")
                .params(foreignScope, TENANT, "foreign-" + foreignScope, "/mcp/foreign-" + foreignScope).update());
        createDirect(name, foreignScope.toString(), "# Ok").expectStatus().isForbidden();
        // The name stays reserved while the submission above is open.
        createDirect(name, SCOPE_COMPANY, "# Ok").expectStatus().is4xxClientError()
                .expectBody(String.class).value(body -> assertThat(body).contains("SUB-"));
    }

    private WebTestClient.ResponseSpec createDirect(String name, String scopeId, String markdown) {
        return client.post().uri("/api/v1/skills")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("categoryId", CATEGORY_BACKEND, "scopeId", scopeId, "name", name,
                        "contentMarkdown", markdown))
                .exchange();
    }

    private Map<String, String> files(String script) {
        return Map.of("SKILL.md", "---\nname: it-round\ndescription: \"Freigaberunde im Test\"\nlicense: MIT\n---\n\n# Runde\n",
                "CHANGELOG.md", "# 1.0.0\n- Test\n", "scripts/run.sh", script);
    }

    private String createSubmission(String script) {
        byte[] body = client.post().uri("/api/v1/submissions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("kind", "NEW", "skillName", "it-round-" + UUID.randomUUID().toString().substring(0, 8),
                        "targetScopeId", SCOPE_COMPANY, "proposedVersion", "1.0.0", "files", files(script)))
                .exchange().expectStatus().isCreated().expectBody().returnResult().getResponseBody();
        return json.readTree(body).get("id").asText();
    }

    /** The pipeline result is not the subject here, so the state after the checks is set directly. */
    private void submitAndReachReview(String id) {
        client.post().uri("/api/v1/submissions/" + id + "/submit")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange().expectStatus().isOk();
        setState(id, "IN_REVIEW");
    }

    private void setState(String id, String state) {
        tenantTx.runVoid(TENANT, () -> jdbc.sql("update submission set state = ? where id = ?")
                .params(state, UUID.fromString(id)).update());
    }

    private JsonNode decide(String id, String decision, String basis) {
        return json.readTree(client.post().uri("/api/v1/submissions/" + id + "/decisions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("decision", decision, "basis", basis, "comment", "Test"))
                .exchange().expectStatus().isOk().expectBody().returnResult().getResponseBody());
    }
}
