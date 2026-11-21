package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.gateway.ChatCompletionsController;
import de.papplic.ccr.iam.AppUser;
import de.papplic.ccr.iam.AppUserRepository;
import de.papplic.ccr.iam.PatAuthenticationManager;
import de.papplic.ccr.iam.PersonalAccessToken;
import de.papplic.ccr.iam.PersonalAccessTokenRepository;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.RoleBinding;
import de.papplic.ccr.iam.RoleBindingRepository;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.portal.ServiceTokenGuard;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * End-to-End: die echten Umschläge der Sender (Pipeline {@code review.completed}, company-brain
 * {@code wiki.updated}) laufen durch Intake, Ereignisauswahl und Nachweis-Builder.
 *
 * <p>Die Beispiele unter {@code sender-samples/} sind echte Ausgaben der Sender-Funktionen
 * (siehe Testressourcen). Das {@code wiki.updated}-Beispiel stammt vom frueheren Code-Wiki-Sender und
 * traegt nun company-brain als Quellsystem; company-brain sendet das Ereignis selbst noch nicht. Sie tragen feste Werte ({@code TASK-1}, Merge {@code bbbbbbb}), deshalb
 * bekommt jeder Test einen eigenen Mandanten mit eigenem Benutzer: Der Builder liest Ereignisse je
 * Aufgabe über den ganzen Mandanten, und gleiche Werte aus anderen Tests würden sonst mitzählen.
 * Pro Lauf bekommt jeder Umschlag eine frische {@code event_id}; der übrige Inhalt bleibt unverändert.
 *
 * <p>Die Aufgaben-Verknüpfung (task.done, merge.approved, release.deployed) erzeugt der Test selbst,
 * weil die Sender-Umschläge keine Release-Kennung tragen.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EvidenceEndToEndTest extends BaseIntegrationTest {

    private static final String EVENTS = "/api/v1/events";
    private static final String RELEASES = "/api/v1/evidence/releases";
    private static final String AUTH = "Authorization";
    private static final String OCCURRED = "2026-11-13T10:00:00Z";
    private static final String PIPELINE_SAMPLE = "sender-samples/pipeline-review-completed.json";
    private static final String WIKI_SAMPLE = "sender-samples/company-brain-wiki-updated.json";
    /** Task und Merge-Commit aus dem Pipeline-Beispiel; Review und Merge müssen dazu passen. */
    private static final String TASK = "TASK-1";
    private static final String MERGE_COMMIT = "bbbbbbb";

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private AppUserRepository userRepo;

    @Autowired
    private RoleBindingRepository roleBindingRepo;

    @Autowired
    private PersonalAccessTokenRepository tokenRepo;

    @Test
    void senderSamples_areAccepted_with_201() throws IOException {
        UUID tenant = newTenant();
        send(tenant, sample(PIPELINE_SAMPLE)).expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.status").isEqualTo("accepted");
        send(tenant, sample(WIKI_SAMPLE)).expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.status").isEqualTo("accepted");
    }

    @Test
    void senderSamples_reachBuilder_andFillReviewReportAndKnowledge() throws IOException {
        UUID tenant = newTenant();
        String token = userToken(tenant, "ADMIN");
        String suffix = randomHex(8);
        String releaseId = "R2.3-" + suffix;

        ObjectNode wiki = sample(WIKI_SAMPLE);
        // Die Wiki-Seite hängt über ihre trace_id an der Aufgabe (SQL_WIKI_BY_TRACE).
        String wikiTrace = wiki.get("trace_id").stringValue();

        send(tenant, sample(PIPELINE_SAMPLE)).expectStatus().isCreated();
        send(tenant, wiki).expectStatus().isCreated();
        send(tenant, envelope("release.deployed", randomTrace(), """
                {"release_id": "%s", "environment": "staging",
                 "commit_from": "a1b2c3d", "commit_to": "e4f5a6b", "tasks": ["%s"]}
                """.formatted(releaseId, TASK))).expectStatus().isCreated();
        send(tenant, envelope("task.done", wikiTrace, """
                {"task_ref": "%s", "commits": ["c-%s"], "merge_commit": "%s"}
                """.formatted(TASK, suffix, MERGE_COMMIT))).expectStatus().isCreated();
        send(tenant, envelope("merge.approved", randomTrace(), """
                {"task_ref": "%s", "merge_commit": "%s", "approved_by": "freigabe-e2e"}
                """.formatted(TASK, MERGE_COMMIT))).expectStatus().isCreated();

        webTestClient.post().uri(RELEASES + "/{id}:build", releaseId)
                .header(AUTH, "Bearer " + token)
                .exchange()
                .expectStatus().isCreated();

        String body = webTestClient.get().uri(RELEASES + "/{id}", releaseId)
                .header(AUTH, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode doc = objectMapper.readTree(body);

        SoftAssertions soft = new SoftAssertions();
        soft.assertThat(doc.get("changes").size())
                .as("ein Merge (task.done) muss im Nachweis stehen")
                .isEqualTo(1);
        if (doc.get("changes").size() == 1) {
            JsonNode change = doc.get("changes").get(0);
            soft.assertThat(change.get("review_report").isNull())
                    .as("review_report: das Pipeline-review.completed (TASK-1 / bbbbbbb) muss dem Merge zugeordnet sein")
                    .isFalse();
        }
        soft.assertThat(doc.get("knowledge").size())
                .as("knowledge: wiki.updated mit Seite und Revision muss erfasst werden")
                .isGreaterThan(0);
        soft.assertAll();
    }

    // ---- Mandant und Benutzer je Test -----------------------------------------

    /** Legt einen frischen Mandanten an (Fremdschlüssel auf tenant(id)). */
    private UUID newTenant() {
        UUID id = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> entityManager.createNativeQuery(
                        "INSERT INTO tenant (id, slug, name) VALUES (:id, :slug, 'E2E-Mandant (Test)')")
                .setParameter("id", id)
                .setParameter("slug", "e2e-" + id.toString().substring(0, 8))
                .executeUpdate());
        return id;
    }

    /** Legt einen Benutzer mit Tenant-Rolle und PAT im Mandanten an und liefert den Roh-Token. */
    private String userToken(UUID tenant, String roleName) {
        String username = "e2e-" + randomHex(8).toLowerCase();
        String rawToken = "ccr_" + (randomHex(32) + randomHex(8)).toLowerCase();
        transactionTemplate.executeWithoutResult(status -> {
            activate(tenant);
            AppUser user = new AppUser();
            user.setTenantId(tenant);
            user.setUsername(username);
            user.setEmail(username + "@example.test");
            user.setPasswordHash("unused");
            UUID userId = userRepo.saveAndFlush(user).getId();

            RoleBinding binding = new RoleBinding();
            binding.setTenantId(tenant);
            binding.setUserId(userId);
            binding.setScopeType(ScopeType.TENANT);
            binding.setScopeId(tenant);
            binding.setRole(Role.valueOf(roleName));
            roleBindingRepo.saveAndFlush(binding);

            PersonalAccessToken pat = new PersonalAccessToken();
            pat.setTenantId(tenant);
            pat.setUserId(userId);
            pat.setName("e2e-test");
            pat.setTokenHash(PatAuthenticationManager.sha256Hex(rawToken));
            pat.setTokenPrefix(rawToken.substring(0, 8));
            tokenRepo.saveAndFlush(pat);
        });
        return rawToken;
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }

    // ---- Hilfsfunktionen ----------------------------------------------------

    /** Liest einen Sender-Umschlag aus den Testressourcen und vergibt eine frische event_id. */
    private ObjectNode sample(String resource) throws IOException {
        String text = new ClassPathResource(resource).getContentAsString(StandardCharsets.UTF_8);
        ObjectNode node = (ObjectNode) objectMapper.readTree(text);
        node.put("event_id", UUID.randomUUID().toString());
        return node;
    }

    private WebTestClient.ResponseSpec send(UUID tenant, ObjectNode event) {
        return send(tenant, objectMapper.writeValueAsString(event));
    }

    private WebTestClient.ResponseSpec send(UUID tenant, String body) {
        return webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(ChatCompletionsController.HEADER_TENANT, tenant.toString())
                .bodyValue(body)
                .exchange();
    }

    private static String envelope(String eventType, String traceId, String payloadJson) {
        return """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "occurred_at": "%s",
                  "trace_id": "%s",
                  "source": { "system": "speclab", "instance": "speclab-test-1" },
                  "payload": %s
                }
                """.formatted(UUID.randomUUID(), eventType, OCCURRED, traceId, payloadJson);
    }

    private static String randomTrace() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String randomHex(int length) {
        return UUID.randomUUID().toString().replace("-", "").substring(0, length).toUpperCase();
    }
}
