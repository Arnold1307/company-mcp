package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.TprItem;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.catalog.TprItemVersion;
import de.papplic.ccr.catalog.TprItemVersionRepository;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests für die Security-Befunde SEC-1 bis SEC-5 aus
 * {@code docs/superpowers/specs/2026-11-05-company-mcp-analyse-und-governance-design.md}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityFindingsIntegrationTest extends BaseIntegrationTest {

    // Shared with application-test.yml (company-mcp.service-token)
    private static final String SERVICE_TOKEN = "test-service-token";

    @Autowired
    private WebTestClient client;

    @Autowired
    private TprItemRepository itemRepository;

    @Autowired
    private TprItemVersionRepository versionRepository;

    @Autowired
    private TenantContext tenantContext;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    @BeforeEach
    @AfterEach
    void cleanUpSecurityTestItems() {
        new TransactionTemplate(transactionManager).execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            entityManager.createNativeQuery(
                    "DELETE FROM tpr_item_version WHERE item_id IN (SELECT id FROM tpr_item WHERE name LIKE 'sec-%')")
                    .executeUpdate();
            entityManager.createNativeQuery(
                    "DELETE FROM tpr_item WHERE name LIKE 'sec-%'")
                    .executeUpdate();
            return null;
        });
    }

    /**
     * SEC-1: Eine bereits veröffentlichte Version bleibt unverändert. Ein Sync mit
     * abweichendem Inhalt und gleicher Versionsnummer wird mit 409 abgelehnt.
     */
    @Test
    void sync_sameVersionWithDifferentContent_isConflictAndKeepsContent() {
        String name = "sec-1-immutable-skill";
        sync(name, "1.0.0", "original-content-A");

        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload(name, "1.0.0", "tampered-content-B"))
                .exchange()
                .expectStatus().isEqualTo(409);

        assertThat(publishedContent(name, "1.0.0"))
                .as("PUBLISHED content must stay unchanged; a change needs a new version")
                .isEqualTo("original-content-A");
    }

    /**
     * SEC-1 (Gegenprobe): Ein erneuter Sync mit identischem Inhalt ist ein No-op und liefert 200.
     */
    @Test
    void sync_sameVersionWithIdenticalContent_isIdempotent() {
        String name = "sec-1-idempotent-skill";
        sync(name, "1.0.0", "same-content");

        sync(name, "1.0.0", "same-content");

        assertThat(publishedContent(name, "1.0.0")).isEqualTo("same-content");
    }

    /**
     * SEC-2: Ein Inhalt mit falscher Prüfsumme wird abgelehnt (400).
     */
    @Test
    void sync_wrongSha256_isRejected() {
        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload("sec-2-checksum-skill", "1.0.0", "content-X", "0".repeat(64)))
                .exchange()
                .expectStatus().isBadRequest();
    }

    /**
     * SEC-2: Ohne Prüfsumme wird nicht synchronisiert (400).
     */
    @Test
    void sync_withoutSha256_isRejected() {
        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload("sec-2-missing-skill", "1.0.0", "content-Y", null))
                .exchange()
                .expectStatus().isBadRequest();
    }

    /**
     * SEC-3: Kosten melden geht nur mit Dienst-Token. Ein Nutzer-PAT mit Schreibrolle
     * reicht nicht (401).
     */
    @Test
    void costReport_withPatButWithoutServiceToken_isRejected() {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\"SEC-3-TICKET\",\"costEur\":1.25}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    /**
     * SEC-3: Ohne Anmeldung und ohne Dienst-Token wird nichts gespeichert (401).
     */
    @Test
    void costReport_withoutAnyCredential_isRejected() {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .bodyValue("{\"tenantId\":\"" + TestSeeds.TENANT_PAPPLIC + "\",\"laufRef\":\"SEC-3-TICKET\",\"costEur\":1.25}")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    /**
     * SEC-4: Die mandantenweite Kostensicht ist nur für ADMIN lesbar. Carol (keine Rolle)
     * und Bob (EDITOR) bekommen 403.
     */
    @Test
    void costTotals_forUserWithoutAdminRole_isForbidden() {
        client.get().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();

        client.get().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    /**
     * SEC-5: Das Modell-Register ist nur mit gültigem Token lesbar.
     */
    @Test
    void approvedModels_withoutAuthentication_isUnauthorized() {
        client.get().uri("/api/v1/models/approved")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    /**
     * Gegenprobe: Der ADMIN sieht die Kostensicht weiterhin.
     */
    @Test
    void costTotals_byAdmin_stillWorks() {
        client.get().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    private void sync(String name, String version, String content) {
        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload(name, version, content))
                .exchange()
                .expectStatus().isOk();
    }

    private String publishedContent(String name, String versionNumber) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            Optional<TprItem> item = itemRepository.findByTenantIdAndNameAndScopeTypeAndScopeId(
                    TestSeeds.TENANT_PAPPLIC, name, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC);
            assertThat(item).as("synced item").isPresent();
            return versionRepository.findByItemIdAndVersionNumber(item.get().getId(), versionNumber)
                    .map(TprItemVersion::getContent)
                    .orElseThrow();
        });
    }

    /** Payload mit echter SHA-256-Prüfsumme des Inhalts, sofern nicht ausdrücklich überschrieben. */
    private static String payload(String name, String version, String content) {
        return payload(name, version, content, sha256Hex(content));
    }

    private static String payload(String name, String version, String content, String sha256) {
        String shaField = sha256 == null ? "" : ",\n    \"sha256\": \"" + sha256 + "\"";
        return """
                {
                    "skillName": "%s",
                    "displayName": "%s",
                    "version": "%s",
                    "description": "Security finding reproduction",
                    "content": "%s",
                    "itemType": "RESOURCE",
                    "scopeType": "TENANT",
                    "tenantId": "%s"%s
                }
                """.formatted(name, name, version, content, TestSeeds.TENANT_PAPPLIC, shaField);
    }

    private static String sha256Hex(String content) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
