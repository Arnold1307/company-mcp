package de.papplic.ccr.evidence;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WS-06 T7: Nachweis-Endpunkte (Spec A-4 JSON und HTML, A-5 Revisionen, A-7 Rechte).
 *
 * <p>Jeder Test legt eigene Release-, Spec- und Aufgaben-Kennungen an, weil die Datenbank
 * über alle Testklassen geteilt wird.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EvidenceControllerIntegrationTest extends BaseIntegrationTest {

    private static final String RELEASES = "/api/v1/evidence/releases";
    private static final String EVENTS = "/api/v1/events";
    private static final String AUTH = "Authorization";
    private static final String OCCURRED = "2026-11-13T10:00:00Z";
    private static final String CHECKSUM = "sha256:51a3b55918233b178c06474b5d42dd603131decb3c243716d34a3ea79f317085";

    @Autowired
    private WebTestClient webTestClient;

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

    private final List<UUID> createdUsers = new ArrayList<>();

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void buildThenGet_json_is_200_with_schema_version_and_revision() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.schema_version").isEqualTo("sdlc-evidence/v1")
                .jsonPath("$.release.id").isEqualTo(s.releaseId())
                .jsonPath("$.release.revision").isEqualTo(1)
                .jsonPath("$.release.environment").isEqualTo("staging")
                .jsonPath("$.integrity.hash").exists();
    }

    @Test
    void releases_lists_latest_evidence_for_the_current_tenant() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        webTestClient.get().uri(RELEASES)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].releaseId").isEqualTo(s.releaseId())
                .jsonPath("$[0].status").isEqualTo("with_gaps")
                .jsonPath("$[0].builtAt").exists();
    }

    @Test
    void json_before_any_build_is_404() {
        Scenario s = seedRelease("Freigabe Test");

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void html_is_200_contains_release_id_and_escapes_values() {
        Scenario s = seedRelease("Freigabe <Test&Co>");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        webTestClient.get().uri(RELEASES + "/{id}.html", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                .expectBody(String.class).value(html -> {
                    assertThat(html).contains(s.releaseId());
                    assertThat(html).contains("Freigabe &lt;Test&amp;Co&gt;");
                    assertThat(html).doesNotContain("<Test&Co>");
                });
    }

    @Test
    void noRole_is_403_for_read_and_build_and_anonymous_is_401() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        // Carol hat keine Rollenbindung.
        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri(RELEASES)
                .header(AUTH, "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri(RELEASES + "/{id}.html", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange().expectStatus().isForbidden();
        build(s.releaseId(), TestSeeds.CAROL_TOKEN).expectStatus().isForbidden();

        // Bob ist Projektmitglied, aber kein Tenant-ADMIN: Lesen ist nicht freigegeben (siehe Bericht).
        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange().expectStatus().isForbidden();

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void secondBuild_creates_revision2_with_previous_hash_of_revision1() throws Exception {
        Scenario s = seedRelease("Freigabe Test");

        String first = build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode firstDoc = objectMapper.readTree(first);
        assertThat(firstDoc.get("release").get("revision").asInt()).isEqualTo(1);
        String hashOfRevision1 = firstDoc.get("integrity").get("hash").stringValue();

        String second = build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated()
                .expectBody(String.class).returnResult().getResponseBody();
        JsonNode secondDoc = objectMapper.readTree(second);
        assertThat(secondDoc.get("release").get("revision").asInt()).isEqualTo(2);
        assertThat(secondDoc.get("integrity").get("previous_hash").stringValue()).isEqualTo(hashOfRevision1);

        // Die Lesung liefert die neueste Revision.
        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.release.revision").isEqualTo(2)
                .jsonPath("$.integrity.previous_hash").isEqualTo(hashOfRevision1);
    }

    @Test
    void storedRevision_cannot_be_updated_or_deleted() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery(
                            "UPDATE evidence_revision SET hash = 'sha256:" + "0".repeat(64)
                                    + "' WHERE release_id = :id")
                    .setParameter("id", s.releaseId())
                    .executeUpdate();
        })).hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery("DELETE FROM evidence_revision WHERE release_id = :id")
                    .setParameter("id", s.releaseId())
                    .executeUpdate();
        })).hasMessageMatching("(?s).*(permission denied|unveraenderlich).*");
    }

    @Test
    void pdf_is_200_application_pdf_and_starts_with_pdf_magic() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        byte[] pdf = webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PDF)
                .expectBody(byte[].class).returnResult().getResponseBody();

        assertThat(pdf).isNotNull();
        assertThat(new String(pdf, 0, Math.min(4, pdf.length), StandardCharsets.US_ASCII)).isEqualTo("%PDF");
    }

    @Test
    void pdf_without_role_is_403() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();

        // Carol hat keine Rollenbindung, Bob ist kein Tenant-ADMIN.
        webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange().expectStatus().isForbidden();
    }

    @Test
    void pdf_for_unknown_release_is_404() {
        String unknown = "R9.9-" + randomHex(8);

        webTestClient.get().uri(RELEASES + "/{id}.pdf", unknown)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void unknownRelease_is_404_on_build_and_read() {
        String unknown = "R9.9-" + randomHex(8);

        build(unknown, TestSeeds.ALICE_TOKEN).expectStatus().isNotFound();
        webTestClient.get().uri(RELEASES + "/{id}", unknown)
                .header(AUTH, "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void auditor_can_read_json_html_and_pdf_but_cannot_build() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();
        String auditor = userWithTenantRole("AUDITOR");

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + auditor)
                .exchange().expectStatus().isOk();
        webTestClient.get().uri(RELEASES + "/{id}.html", s.releaseId())
                .header(AUTH, "Bearer " + auditor)
                .exchange().expectStatus().isOk();
        webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + auditor)
                .exchange().expectStatus().isOk()
                .expectBody(byte[].class)
                .value(pdf -> assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF"));

        build(s.releaseId(), auditor).expectStatus().isForbidden();
    }

    @Test
    void release_manager_can_read_json_html_and_pdf_but_cannot_build() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();
        String releaseManager = userWithTenantRole("RELEASE_MANAGER");

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + releaseManager)
                .exchange().expectStatus().isOk();
        webTestClient.get().uri(RELEASES + "/{id}.html", s.releaseId())
                .header(AUTH, "Bearer " + releaseManager)
                .exchange().expectStatus().isOk();
        webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + releaseManager)
                .exchange().expectStatus().isOk()
                .expectBody(byte[].class)
                .value(pdf -> assertThat(new String(pdf, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF"));

        build(s.releaseId(), releaseManager).expectStatus().isForbidden();
    }

    @Test
    void viewer_cannot_read_json_html_or_pdf() {
        Scenario s = seedRelease("Freigabe Test");
        build(s.releaseId(), TestSeeds.ALICE_TOKEN).expectStatus().isCreated();
        String viewer = userWithTenantRole("VIEWER");

        webTestClient.get().uri(RELEASES + "/{id}", s.releaseId())
                .header(AUTH, "Bearer " + viewer)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri(RELEASES + "/{id}.html", s.releaseId())
                .header(AUTH, "Bearer " + viewer)
                .exchange().expectStatus().isForbidden();
        webTestClient.get().uri(RELEASES + "/{id}.pdf", s.releaseId())
                .header(AUTH, "Bearer " + viewer)
                .exchange().expectStatus().isForbidden();
    }

    @AfterEach
    void removeCreatedUsers() {
        if (createdUsers.isEmpty()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            for (UUID userId : createdUsers) {
                roleBindingRepo.findByUserId(userId).forEach(roleBindingRepo::delete);
                tokenRepo.findByUserId(userId).forEach(tokenRepo::delete);
                userRepo.findById(userId).ifPresent(userRepo::delete);
            }
        });
        createdUsers.clear();
    }

    /**
     * Legt einen eigenen Testbenutzer mit Tenant-Rolle und PAT an und liefert den Roh-Token.
     * E-Mail-Adresse nur auf der Domain example.test.
     */
    private String userWithTenantRole(String roleName) {
        String suffix = randomHex(8).toLowerCase();
        String username = "evidence-" + roleName.toLowerCase() + "-" + suffix;
        String rawToken = "ccr_" + (randomHex(32) + randomHex(8)).toLowerCase();
        return transactionTemplate.execute(status -> {
            activate(TestSeeds.TENANT_PAPPLIC);
            AppUser user = new AppUser();
            user.setTenantId(TestSeeds.TENANT_PAPPLIC);
            user.setUsername(username);
            user.setEmail(username + "@example.test");
            user.setPasswordHash("unused");
            UUID userId = userRepo.saveAndFlush(user).getId();
            createdUsers.add(userId);

            RoleBinding binding = new RoleBinding();
            binding.setTenantId(TestSeeds.TENANT_PAPPLIC);
            binding.setUserId(userId);
            binding.setScopeType(ScopeType.TENANT);
            binding.setScopeId(TestSeeds.TENANT_PAPPLIC);
            binding.setRole(Role.valueOf(roleName));
            roleBindingRepo.saveAndFlush(binding);

            PersonalAccessToken pat = new PersonalAccessToken();
            pat.setTenantId(TestSeeds.TENANT_PAPPLIC);
            pat.setUserId(userId);
            pat.setName("evidence-test");
            pat.setTokenHash(PatAuthenticationManager.sha256Hex(rawToken));
            pat.setTokenPrefix(rawToken.substring(0, 8));
            tokenRepo.saveAndFlush(pat);
            return rawToken;
        });
    }

    // ---- Hilfsfunktionen ----------------------------------------------------

    private record Scenario(String releaseId, String specRef, String taskRef) {}

    /**
     * Legt ein Release mit release.deployed, einer freigegebenen Spec und einem Merge ohne
     * Prüfbericht und ohne menschliche Freigabe an. Der Nachweis ist dadurch "mit Lücken".
     */
    private Scenario seedRelease(String approvedBy) {
        String suffix = randomHex(8);
        Scenario s = new Scenario("R2.3-" + suffix, "SPEC-EV-" + suffix, "TASK-" + suffix);

        post(envelope("release.deployed", null, """
                {"release_id": "%s", "environment": "staging",
                 "commit_from": "a1b2c3d", "commit_to": "e4f5a6b", "tasks": ["%s"]}
                """.formatted(s.releaseId(), s.taskRef())));
        post(envelope("spec.approved", specRef(s.specRef()), """
                {"approved_by": "%s",
                 "criteria": [{"id": "AK-1", "text": "Passwortlaenge wird geprueft"}]}
                """.formatted(approvedBy)));
        post(envelope("task.done", specRef(s.specRef()), """
                {"task_ref": "%s", "commits": ["c-%s"], "merge_commit": "m-%s"}
                """.formatted(s.taskRef(), suffix, suffix)));
        return s;
    }

    private WebTestClient.ResponseSpec post(String body) {
        return webTestClient.post().uri(EVENTS)
                .contentType(MediaType.APPLICATION_JSON)
                .header(ServiceTokenGuard.HEADER, "test-service-token")
                .header(de.papplic.ccr.gateway.ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated();
    }

    private WebTestClient.ResponseSpec build(String releaseId, String token) {
        return webTestClient.post().uri(RELEASES + "/{id}:build", releaseId)
                .header(AUTH, "Bearer " + token)
                .exchange();
    }

    private void activate(UUID tenantId) {
        entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                .setParameter("id", tenantId.toString())
                .getSingleResult();
    }

    private static String specRef(String ref) {
        return """
                {"ref": "%s", "version": 1, "checksum": "%s"}""".formatted(ref, CHECKSUM);
    }

    private static String envelope(String eventType, String specRefJson, String payloadJson) {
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
                """.formatted(UUID.randomUUID(), eventType, OCCURRED,
                UUID.randomUUID().toString().replace("-", ""), spec, payloadJson);
    }

    private static String randomHex(int length) {
        return UUID.randomUUID().toString().replace("-", "").substring(0, length).toUpperCase();
    }
}
