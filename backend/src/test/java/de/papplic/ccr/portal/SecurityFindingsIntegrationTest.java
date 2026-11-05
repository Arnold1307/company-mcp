package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.catalog.TprItemVersionRepository;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduktionstests für die Security-Befunde aus
 * {@code docs/superpowers/specs/2026-11-05-company-mcp-analyse-und-governance-design.md}.
 *
 * <p>Jeder Test beschreibt das <em>gewünschte</em> Verhalten. Die Tests sind mit
 * {@link Disabled} markiert, weil sie den heutigen Stand (die Lücke) abbilden. Sie
 * werden aktiviert, sobald der jeweilige Befund behoben ist. Die Begründung steht
 * jeweils am Test.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "company-mcp.service-token=security-findings-it-token")
class SecurityFindingsIntegrationTest extends BaseIntegrationTest {

    private static final String SERVICE_TOKEN = "security-findings-it-token";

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

    /**
     * SEC-1 (hoch): Ein erneutes Senden derselben Version ändert den Inhalt einer
     * bereits veröffentlichten Version in place. Der Inhalt einer PUBLISHED-Version
     * ist unveränderlich (CLAUDE.md, Key Constraints). Ein Sync darf also weder
     * den Inhalt noch die Version still verändern.
     */
    @Test
    @Disabled("SEC-1: CatalogSyncService überschreibt den Inhalt einer PUBLISHED-Version. Aktivieren, wenn behoben.")
    void sync_sameVersionTwice_doesNotChangePublishedContent() {
        String name = "sec-1-immutable-skill";
        sync(name, "1.0.0", "original-content-A", null);

        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload(name, "1.0.0", "tampered-content-B", null))
                .exchange();

        assertThat(publishedContent(name, "1.0.0"))
                .as("PUBLISHED content must stay unchanged; a change needs a new version")
                .isEqualTo("original-content-A");
    }

    /**
     * SEC-2 (hoch): Das Feld {@code sha256} wird angenommen, aber nie geprüft.
     * Ein Inhalt mit falscher Prüfsumme muss abgelehnt werden (400), damit der
     * Inhalt auf dem Weg von KANON unverändert ankommt.
     */
    @Test
    @Disabled("SEC-2: sha256 im KanonSyncRequest wird nicht verifiziert. Aktivieren, wenn behoben.")
    void sync_wrongSha256_isRejected() {
        String name = "sec-2-checksum-skill";
        String wrongChecksum = "0".repeat(64);

        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload(name, "1.0.0", "content-X", wrongChecksum))
                .exchange()
                .expectStatus().isBadRequest();
    }

    /**
     * SEC-3 (hoch): {@code POST /api/v1/analytics/kosten} verlangt keine Rolle.
     * Carol hat keine Projektrolle und keine TENANT-Rolle und darf trotzdem
     * Kosten für beliebige Läufe melden. Die Summen sind dadurch manipulierbar.
     * Erwartet wird 403 für Nutzer ohne Schreibrecht.
     */
    @Test
    @Disabled("SEC-3: Kosten-POST ohne RBAC. Aktivieren, nachdem die Schreibberechtigung festgelegt ist.")
    void costReport_byUserWithoutWriteRole_isForbidden() {
        client.post().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .bodyValue("{\"laufRef\":\"SEC-3-TICKET\",\"costEur\":1.25}")
                .exchange()
                .expectStatus().isForbidden();
    }

    /**
     * SEC-4 (mittel): Die mandantenweiten Kostensummen sind für jeden angemeldeten
     * Nutzer lesbar, auch für Nutzer ohne Rolle. Erwartet wird 403 für Carol.
     */
    @Test
    @Disabled("SEC-4: Kosten-GET ohne RBAC. Aktivieren, nachdem die Leseberechtigung festgelegt ist.")
    void costTotals_byUserWithoutRole_isForbidden() {
        client.get().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }

    /**
     * SEC-5 (mittel): {@code /api/v1/models/**} ist per {@code permitAll} öffentlich.
     * Das Freigabe-Register (welche Modelle für welche Datenklasse zugelassen sind)
     * sollte nur mit gültigem Token lesbar sein. Die Prüfung
     * {@code /models/check} bleibt dabei ebenfalls geschützt.
     */
    @Test
    @Disabled("SEC-5: Modell-Register ist ohne Anmeldung lesbar. Aktivieren, wenn die Entscheidung umgesetzt ist.")
    void approvedModels_withoutAuthentication_isUnauthorized() {
        client.get().uri("/api/v1/models/approved")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    /**
     * Gegenprobe, läuft heute schon grün: Ein gültiger Token liefert die Kosten
     * (Alice ist ADMIN). Sichert ab, dass die Sperre aus SEC-3 und SEC-4 nicht
     * die Admin-Sicht mit abschneidet.
     */
    @Test
    void costTotals_byAdmin_stillWorks() {
        client.get().uri("/api/v1/analytics/kosten")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();
    }

    private void sync(String name, String version, String content, String sha256) {
        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload(name, version, content, sha256))
                .exchange()
                .expectStatus().isOk();
    }

    private String publishedContent(String name, String versionNumber) {
        return new TransactionTemplate(transactionManager).execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            Optional<de.papplic.ccr.catalog.TprItem> item = itemRepository
                    .findByTenantIdAndNameAndScopeTypeAndScopeId(
                            TestSeeds.TENANT_PAPPLIC, name, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC);
            assertThat(item).as("synced item").isPresent();
            return versionRepository.findByItemIdAndVersionNumber(item.get().getId(), versionNumber)
                    .map(de.papplic.ccr.catalog.TprItemVersion::getContent)
                    .orElseThrow();
        });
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
}
