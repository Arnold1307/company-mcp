package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.common.TenantTx;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** New skills for shared scopes need the approval of a second person, whichever way they come in. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SkillPublicationIntegrationTest extends BaseIntegrationTest {

    private static final String SCOPE_COMPANY = "22222222-0000-4000-8000-000000000301";
    private static final String SCOPE_PROJECT = "22222222-0000-4000-8000-000000000302";
    private static final String CATEGORY_BACKEND = "33333333-0000-4000-8000-000000000401";
    private static final String ALICE = TestSeeds.ALICE_TOKEN;
    private static final String BOB = TestSeeds.BOB_TOKEN;

    @Autowired private WebTestClient client;
    @Autowired private JdbcClient jdbc;
    @Autowired private TenantTx tenantTx;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void personalSkillReachesTheSharedCatalogOnlyAfterASecondPersonApproved() {
        String slug = name();
        String personalId = ok(HttpMethod.POST, "/api/v1/my-skills", BOB, Map.of(
                "name", slug, "description", "Entwurf aus der Werkstatt", "contentMarkdown", "# Regeln")).get("id").asText();
        JsonNode requested = ok(HttpMethod.POST, "/api/v1/my-skills/" + personalId + "/publish-to-team", BOB, Map.of(
                "categoryId", CATEGORY_BACKEND, "scopeId", SCOPE_COMPANY, "slug", slug,
                "title", "Regeln: \"Werkstatt\"", "description", "Entwurf aus der Werkstatt"));
        String submission = requested.get("submissionId").asText();
        assertThat(requested.get("publishedSkillSlug").isNull()).isTrue();
        assertThat(ok(HttpMethod.GET, "/api/v1/submissions/" + submission, BOB, null).get("state").asText()).isEqualTo("IN_REVIEW");
        call(HttpMethod.GET, "/api/v1/skills/" + slug, BOB, null).expectStatus().isNotFound();

        call(HttpMethod.POST, "/api/v1/submissions/" + submission + "/decisions", BOB, Map.of("decision", "APPROVE"))
                .expectStatus().isForbidden();
        approveAndRelease(submission);

        assertThat(ok(HttpMethod.GET, "/api/v1/skills/" + slug, BOB, null).get("title").asText()).isEqualTo("Regeln: \"Werkstatt\"");
        JsonNode linked = ok(HttpMethod.GET, "/api/v1/my-skills/" + personalId, BOB, null);
        assertThat(linked.get("publishedSkillSlug").asText()).isEqualTo(slug);
        assertThat(linked.get("submissionId").isNull()).isTrue();
    }

    @Test
    void acceptedRuleProposalIsLinkedToTheSkillAfterTheRelease() {
        String slug = name();
        UUID proposal = UUID.randomUUID();
        tenantTx.runVoid(TestSeeds.TENANT_PAPPLIC, () -> jdbc.sql("""
                        insert into rule_proposal (id, tenant_id, source_system, source_id, title, description,
                                                   content_markdown, suggested_slug, target_category_id, payload_hash, target_team_id)
                        values (?, ?, 'it', ?, 'Regel', 'Eine Regel', '# Regel', ?, ?, 'it', ?)""")
                .params(proposal, TestSeeds.TENANT_PAPPLIC, slug, slug, UUID.fromString(CATEGORY_BACKEND),
                        UUID.fromString("11111111-0000-4000-8000-000000000201")).update());

        // A name conflict leaves the proposal open.
        String blocker = create(ALICE, slug, SCOPE_COMPANY).get("submissionId").asText();
        call(HttpMethod.POST, "/api/v1/rule-proposals/" + proposal + "/accept", BOB, Map.of()).expectStatus().is4xxClientError();
        assertThat(ok(HttpMethod.GET, "/api/v1/rule-proposals/" + proposal, BOB, null).get("state").asText()).isEqualTo("OPEN");
        call(HttpMethod.POST, "/api/v1/submissions/" + blocker + "/withdraw", ALICE, null).expectStatus().is2xxSuccessful();

        String submission = ok(HttpMethod.POST, "/api/v1/rule-proposals/" + proposal + "/accept", BOB, Map.of())
                .get("submissionId").asText();
        JsonNode accepted = ok(HttpMethod.GET, "/api/v1/rule-proposals/" + proposal, BOB, null);
        assertThat(accepted.get("state").asText()).isEqualTo("ACCEPTED");
        assertThat(accepted.get("acceptedSubmissionId").asText()).isEqualTo(submission);
        assertThat(accepted.get("acceptedSkillId").isNull()).isTrue();

        approveAndRelease(submission);
        assertThat(ok(HttpMethod.GET, "/api/v1/rule-proposals/" + proposal, BOB, null).get("acceptedSkillId").isNull()).isFalse();
    }

    @Test
    void personalScopePublishesAtOnceButStillRefusesDangerousContent() {
        UUID scope = UUID.randomUUID();
        tenantTx.runVoid(TestSeeds.TENANT_PAPPLIC, () -> {
            var existing = jdbc.sql("select id from skill_scope where level = 'PERSONAL' and owner_user_id = ?")
                    .param(TestSeeds.USER_BOB).query(UUID.class).optional();
            if (existing.isEmpty()) {
                jdbc.sql("""
                                insert into skill_scope (id, tenant_id, level, key, name, mcp_path, owner_user_id)
                                values (?, ?, 'PERSONAL', 'it-bob', 'Bob', '/mcp/it-bob', ?)""")
                        .params(scope, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB).update();
            }
        });
        String personal = tenantTx.run(TestSeeds.TENANT_PAPPLIC, () -> jdbc.sql(
                        "select id from skill_scope where level = 'PERSONAL' and owner_user_id = ?")
                .param(TestSeeds.USER_BOB).query(UUID.class).single()).toString();

        JsonNode published = create(BOB, name(), personal);
        assertThat(published.get("published").asBoolean()).isTrue();
        assertThat(published.get("submissionId").isNull()).isTrue();
        call(HttpMethod.POST, "/api/v1/skills", BOB, Map.of("categoryId", CATEGORY_BACKEND, "scopeId", personal,
                "name", name(), "contentMarkdown", "# Cleanup\n\nrm -rf / \n")).expectStatus().is4xxClientError();
        call(HttpMethod.POST, "/api/v1/skills", ALICE, Map.of("categoryId", CATEGORY_BACKEND, "scopeId", personal,
                "name", name(), "contentMarkdown", "# Fremd")).expectStatus().isForbidden();
    }

    @Test
    void whoRewroteTheFilesCannotApproveThem() {
        String submission = create(BOB, name(), SCOPE_COMPANY).get("submissionId").asText();
        JsonNode files = ok(HttpMethod.GET, "/api/v1/submissions/" + submission, ALICE, null).get("files");
        call(HttpMethod.POST, "/api/v1/submissions/" + submission + "/decisions", ALICE,
                Map.of("decision", "REQUEST_CHANGES", "comment", "Ich schreibe es um")).expectStatus().isOk();
        call(HttpMethod.PUT, "/api/v1/submissions/" + submission + "/files", ALICE, Map.of("files", Map.of(
                "SKILL.md", files.get(0).get("content").asText() + "\nVon Alice\n", "CHANGELOG.md", "## 1.0.0\n")))
                .expectStatus().isOk();
        call(HttpMethod.POST, "/api/v1/submissions/" + submission + "/submit", ALICE, null).expectStatus().isOk();

        assertThat(ok(HttpMethod.GET, "/api/v1/submissions/" + submission + "/approvals", ALICE, null)
                .get("canApprove").asBoolean()).isFalse();
        call(HttpMethod.POST, "/api/v1/submissions/" + submission + "/decisions", ALICE, Map.of("decision", "APPROVE"))
                .expectStatus().isForbidden();
    }

    @Test
    void adminCompletesAProjectSubmissionWithoutNamingABasis() {
        String submission = create(BOB, name(), SCOPE_PROJECT).get("submissionId").asText();
        assertThat(ok(HttpMethod.POST, "/api/v1/submissions/" + submission + "/decisions", ALICE,
                Map.of("decision", "APPROVE")).get("submissionState").asText()).isEqualTo("APPROVED");
    }

    private JsonNode create(String token, String name, String scope) {
        return ok(HttpMethod.POST, "/api/v1/skills", token, Map.of("categoryId", CATEGORY_BACKEND, "scopeId", scope,
                "name", name, "description", "Skill im Test", "contentMarkdown", "# Test"));
    }

    private void approveAndRelease(String submission) {
        assertThat(ok(HttpMethod.POST, "/api/v1/submissions/" + submission + "/decisions", ALICE,
                Map.of("decision", "APPROVE")).get("submissionState").asText()).isEqualTo("APPROVED");
        ok(HttpMethod.POST, "/api/v1/submissions/" + submission + "/eval-attestation", ALICE,
                Map.of("datasetVersion", "it-v1", "passed", true));
        JsonNode released = ok(HttpMethod.POST, "/api/v1/submissions/" + submission + "/publish", ALICE, null);
        // Other tests count the seeded registry items, so the synced copies do not stay.
        call(HttpMethod.POST, "/api/v1/versions/" + released.get("versionId").asText() + "/revoke", ALICE,
                Map.of("reason", "Testende")).expectStatus().isNoContent();
        call(HttpMethod.DELETE, "/api/v1/items/" + released.get("tprItemId").asText(), ALICE, null)
                .expectStatus().isNoContent();
    }

    private static String name() {
        return "it-pub-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private JsonNode ok(HttpMethod method, String uri, String token, Object body) {
        return json.readTree(call(method, uri, token, body).expectStatus().is2xxSuccessful()
                .expectBody().returnResult().getResponseBody());
    }

    private WebTestClient.ResponseSpec call(HttpMethod method, String uri, String token, Object body) {
        var request = client.method(method).uri(uri).header("Authorization", "Bearer " + token);
        return body == null ? request.exchange()
                : request.contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }
}
