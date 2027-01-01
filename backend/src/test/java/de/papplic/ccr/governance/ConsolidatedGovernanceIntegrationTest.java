package de.papplic.ccr.governance;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.resolution.TprResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConsolidatedGovernanceIntegrationTest extends BaseIntegrationTest {

    private static final String SERVICE_TOKEN = "test-service-token";
    private static final UUID SCOPE_COMPANY_PAPPLIC = UUID.fromString("22222222-0000-4000-8000-000000000301");
    private static final UUID CATEGORY_BACKEND = UUID.fromString("33333333-0000-4000-8000-000000000401");

    @Autowired
    private WebTestClient client;

    @Autowired
    private TprResolver tprResolver;

    @Autowired
    private JdbcClient jdbc;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void orgCatalogFacetsTrendsAndSocialFlow() {
        client.get().uri("/api/v1/me")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.username").isEqualTo("alice")
                .jsonPath("$.teams.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(2))
                .jsonPath("$.scopes.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(2));

        client.get().uri("/api/v1/teams")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(5));

        client.get().uri("/api/v1/skills?sort=popular")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(4));

        client.get().uri("/api/v1/skills?sort=popular")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.items.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(5));

        client.get().uri("/api/v1/skills/facets")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.categories.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(5));

        client.get().uri("/api/v1/skills/spring-boot-architecture-pro")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo("spring-boot-architecture-pro")
                .jsonPath("$.selectedVersion").isEqualTo("1.2.0");

        client.put().uri("/api/v1/skills/spring-boot-architecture-pro/ratings/mine")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("stars", 5, "comment", "Sehr hilfreich!", "anonymous", false))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.stars").isEqualTo(5)
                .jsonPath("$.mine").isEqualTo(true);

        client.post().uri("/api/v1/skills/spring-boot-architecture-pro/like")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.liked").isBoolean();
    }

    @Test
    void personalSkillsDiscoverEvalLabAndRuleProposalFlow() throws Exception {
        // 1. Personal skill CRUD + AI chat + version history
        byte[] psBytes = client.post().uri("/api/v1/my-skills")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "name", "My Custom Spring Review",
                        "description", "Prüft Spring Boot Controller auf saubere Validierung und RLS.",
                        "triggerContext", "Bei Spring Boot REST Änderungen",
                        "contentMarkdown", "# Custom Spring Review\n\nPrüfe `@Valid` und `TenantContext`."
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode psNode = json.readTree(psBytes);
        String psId = psNode.get("id").asText();

        client.get().uri("/api/v1/my-skills/" + psId + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1);

        client.post().uri("/api/v1/my-skills/audit")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "name", "My Custom Spring Review",
                        "description", "Prüft Spring Boot Controller auf saubere Validierung und RLS.",
                        "contentMarkdown", "# Review\n- Prüfe TenantContext"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.score").isNumber();

        // 2. Discover repos
        client.get().uri("/api/v1/discover/repos")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(1));

        // 3. Eval Lab run & history (SCRIPT provider works offline deterministically)
        client.post().uri("/api/v1/evals/run")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "skills", List.of(Map.of("label", "Variant A", "markdown", "# Rule\nAlways use Virtual Threads.")),
                        "models", List.of(Map.of("provider", "SCRIPT", "model", "eval-demo", "label", "Demo (Script)")),
                        "cases", List.of(Map.of("name", "Virtual threads check", "prompt", "How to configure Spring?", "mustContain", List.of("Variant A")))
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.summary.length()").isEqualTo(1);

        client.get().uri("/api/v1/evals/runs")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").value(v -> assertThat(((Number) v).intValue()).isGreaterThanOrEqualTo(1));

        // 4. Rule Proposal Intake via ServiceTokenGuard -> Accept into Catalog
        String uniqueSourceId = "rp-it-" + UUID.randomUUID().toString().substring(0, 8);
        byte[] rpBytes = client.post().uri("/api/v1/rule-proposals")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "sourceSystem", "sdlc-analyzer",
                        "sourceId", uniqueSourceId,
                        "rule_id", uniqueSourceId,
                        "title", "Enforce ProblemDetail Error Responses",
                        "summary", "Alle REST-Fehler im Backend über ProblemDetail (RFC 9457) zurückgeben.",
                        "contentMarkdown", "# Enforce ProblemDetail\n\nVerwende `ProblemDetail` im `@RestControllerAdvice`.",
                        "suggestedSlug", uniqueSourceId
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode rpArray = json.readTree(rpBytes);
        assertThat(rpArray.isArray()).isTrue();
        String proposalId = rpArray.get(0).get("id").asText();

        client.post().uri("/api/v1/rule-proposals/" + proposalId + "/accept")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("categoryId", CATEGORY_BACKEND.toString(), "slug", uniqueSourceId))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo(uniqueSourceId)
                .jsonPath("$.published").isEqualTo(false)
                .jsonPath("$.submissionId").isNotEmpty();
    }

    @Test
    void fullGovernancePipelineFourEyesEvalGatePublishMcpSyncInstallExecuteRevokeAndAuditChain() throws Exception {
        String skillSlug = "it-gov-skill-" + UUID.randomUUID().toString().substring(0, 8);
        String skillMd = """
                ---
                name: %s
                description: "Automatisierte Code-Qualitätsregel für Integrations- und RLS-Tests."
                license: MIT
                author: bob@example.com
                ---
                
                # %s
                
                ## Anweisungen
                - Immer `TenantTx` für V24+ Tabellen verwenden.
                """.formatted(skillSlug, skillSlug);
        String changelogMd = "# Changelog\n\n## 1.0.0\n- Initial release\n";

        // 1. Bob creates a DRAFT submission targeting Company scope (PAPPLIC)
        byte[] createBytes = client.post().uri("/api/v1/submissions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "kind", "NEW",
                        "skillName", skillSlug,
                        "targetScopeId", SCOPE_COMPANY_PAPPLIC.toString(),
                        "categoryId", CATEGORY_BACKEND.toString(),
                        "proposedVersion", "1.0.0",
                        "files", Map.of(
                                "SKILL.md", skillMd,
                                "CHANGELOG.md", changelogMd
                        )
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        String submissionId = json.readTree(createBytes).get("id").asText();

        // 2. Live validation check endpoint
        client.post().uri("/api/v1/quality/validate")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("skillName", skillSlug, "files", Map.of("SKILL.md", skillMd, "CHANGELOG.md", changelogMd)))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.valid").isEqualTo(true);

        // 3. Submit -> triggers synchronous quality pipeline -> state moves to IN_REVIEW
        client.post().uri("/api/v1/submissions/" + submissionId + "/submit")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.state").isEqualTo("IN_REVIEW");

        client.get().uri("/api/v1/submissions/" + submissionId + "/checks")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(6);

        client.get().uri("/api/v1/submissions/" + submissionId + "/score")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.light").isEqualTo("GREEN");

        // 3b. Verify event-triggered APPROVAL_NEEDED notification is listed (both all & unreadOnly) with submission deep-link
        byte[] notifBytes = client.get().uri("/api/v1/notifications?unreadOnly=false")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody().returnResult().getResponseBody();
        JsonNode notifRoot = json.readTree(notifBytes);
        JsonNode matchingNotif = null;
        for (JsonNode n : notifRoot.get("items")) {
            if (("/admin/submissions/" + submissionId).equals(n.get("link").asText())) {
                matchingNotif = n;
                break;
            }
        }
        assertThat(matchingNotif).as("APPROVAL_NEEDED notification for Alice").isNotNull();
        assertThat(matchingNotif.get("title").asText()).contains(skillSlug);

        client.get().uri("/api/v1/notifications?unreadOnly=true")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.unreadCount").value(c -> assertThat(((Number) c).longValue()).isGreaterThanOrEqualTo(1L));

        client.get().uri("/api/v1/notifications/unread-count")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.unreadCount").value(c -> assertThat(((Number) c).longValue()).isGreaterThanOrEqualTo(1L));

        client.post().uri("/api/v1/notifications/" + matchingNotif.get("id").asText() + "/read")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        // 4. Four-Eyes Principle: Bob (author) CANNOT approve his own submission
        client.post().uri("/api/v1/submissions/" + submissionId + "/decisions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("decision", "APPROVE", "comment", "Self approve attempt"))
                .exchange()
                .expectStatus().isForbidden();

        // 5. Alice (ADMIN / Curator) approves -> state becomes APPROVED
        client.post().uri("/api/v1/submissions/" + submissionId + "/decisions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("decision", "APPROVE", "basis", "CURATOR", "comment", "LGTM!"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.submissionState").isEqualTo("APPROVED");

        // 6. Eval Attestation Gate blocks publish if missing
        client.post().uri("/api/v1/submissions/" + submissionId + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(422)
                .expectBody()
                .jsonPath("$.error").isEqualTo("EVAL_ATTESTATION_MISSING");

        // 7. Record passing Eval Attestation
        client.post().uri("/api/v1/submissions/" + submissionId + "/eval-attestation")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("datasetVersion", "v2026-11", "passed", true))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.passed").isEqualTo(true);

        // 8. Publish -> creates Skill + Version + direct MCP CatalogSync (TprItem + TprItemVersion)
        byte[] pubBytes = client.post().uri("/api/v1/submissions/" + submissionId + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isCreated()
                .expectBody().returnResult().getResponseBody();
        JsonNode pubNode = json.readTree(pubBytes);
        String skillId = pubNode.get("skillId").asText();
        String versionId = pubNode.get("versionId").asText();
        String tprItemId = pubNode.get("tprItemId").asText();
        assertThat(tprItemId).isNotBlank();
        assertThat(pubNode.get("tprVersionId").asText()).isNotBlank();

        // Verify MCP TprResolver immediately resolves the newly published skill!
        List<ResolvedItem> resolved = tprResolver.resolve(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
        assertThat(resolved.stream().map(ResolvedItem::name)).contains(skillSlug);

        // 9. Install in DEMO-SHOP project scope, inspect manifest/context-budget/mcp-config, execute skill, check insights
        client.post().uri("/api/v1/scopes/DEMO-SHOP/installations")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("skillId", skillId, "versionRange", "^1.0.0"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.skillName").isEqualTo(skillSlug)
                .jsonPath("$.resolvedVersion").isEqualTo("1.0.0");

        client.get().uri("/api/v1/scopes/DEMO-SHOP/manifest")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.kanonYaml").value(s -> assertThat((String) s).contains(skillSlug));

        client.get().uri("/api/v1/scopes/DEMO-SHOP/context-budget")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.skillCount").value(c -> assertThat(((Number) c).intValue()).isGreaterThanOrEqualTo(1));

        client.get().uri("/api/v1/scopes/DEMO-SHOP/mcp-config")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.projectKey").isEqualTo("DEMO-SHOP");

        client.post().uri("/api/v1/skills/executions/execute")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("skillId", skillId, "scopeKey", "DEMO-SHOP", "params", Map.of("mode", "dry-run")))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.resultStatus").isEqualTo("success");

        client.get().uri("/api/v1/insights/metrics")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.totalSkills").value(c -> assertThat(((Number) c).intValue()).isGreaterThanOrEqualTo(6));

        // 10. Revoke version -> marks skill_version REVOKED and deprecates TprItemVersion so MCP resolution drops it
        client.post().uri("/api/v1/versions/" + versionId + "/revoke")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("reason", "Security vulnerability in sample script"))
                .exchange()
                .expectStatus().isNoContent();

        List<ResolvedItem> resolvedAfterRevoke = tprResolver.resolve(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
        assertThat(resolvedAfterRevoke.stream().map(ResolvedItem::name)).doesNotContain(skillSlug);

        // 11. Verify Governance Audit Hash Chain integrity
        client.get().uri("/api/v1/governance/audit/verify")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.valid").isEqualTo(true)
                .jsonPath("$.checked").value(c -> assertThat(((Number) c).longValue()).isGreaterThanOrEqualTo(4L));

        // 12. Verify FORCE ROW LEVEL SECURITY blocks cross-tenant queries when tenant context is unset or set to another tenant
        Integer countWithoutTenant = jdbc.sql("select count(*) from skill").query(Integer.class).single();
        assertThat(countWithoutTenant).isZero();

        // Clean up the test-created TPR item so existing baseline seed count tests remain at 9
        client.delete().uri("/api/v1/items/" + tprItemId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();
    }
}
