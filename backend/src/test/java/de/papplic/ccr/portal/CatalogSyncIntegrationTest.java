package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.Lifecycle;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.catalog.TprItemVersionRepository;
import de.papplic.ccr.iam.ScopeType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogSyncIntegrationTest extends BaseIntegrationTest {

    // Shared with application-test.yml (company-mcp.service-token)
    private static final String SERVICE_TOKEN = "test-service-token";

    @Autowired
    private WebTestClient client;

    @Autowired
    private TprItemRepository itemRepository;

    @Autowired
    private TprItemVersionRepository versionRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    @AfterEach
    void cleanUpSyncItems() {
        new TransactionTemplate(transactionManager).execute(status -> {
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                    .setParameter("id", TestSeeds.TENANT_PAPPLIC.toString())
                    .getSingleResult();
            entityManager.createNativeQuery(
                    "DELETE FROM tpr_item_version WHERE item_id IN (SELECT id FROM tpr_item WHERE name LIKE 'kanon-sync-%')")
                    .executeUpdate();
            entityManager.createNativeQuery(
                    "DELETE FROM tpr_item WHERE name LIKE 'kanon-sync-%'")
                    .executeUpdate();
            return null;
        });
    }

    @Test
    void syncSkillEndpointCreatesPublishedTprResource() {
        String payload = skillPayload("kanon-sync-test", "1.0.0", "KANON Sync Test", "# KANON Sync Test Content");

        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", "application/json")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payload)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.name").isEqualTo("kanon-sync-test")
                .jsonPath("$.version").isEqualTo("1.0.0")
                .jsonPath("$.status").isEqualTo("PUBLISHED");

        String payloadV2 = skillPayload(
                "kanon-sync-test", "1.1.0", "KANON Sync Test Updated", "# KANON Sync Test Content v1.1.0");

        client.post().uri("/api/v1/items/sync-from-kanon")
                .header("Content-Type", "application/json")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(payloadV2)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.name").isEqualTo("kanon-sync-test")
                .jsonPath("$.version").isEqualTo("1.1.0")
                .jsonPath("$.status").isEqualTo("PUBLISHED");
    }

    @Test
    void missingOrWrongTokenDoesNotPublish() {
        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", "application/json")
                .header(ServiceTokenGuard.HEADER, SERVICE_TOKEN)
                .bodyValue(skillPayload("kanon-sync-token-control", "1.0.0", "Control", "# control"))
                .exchange()
                .expectStatus().isOk();
        assertThat(publishedVersionCount("kanon-sync-token-control")).isEqualTo(1);

        assertRejected("/api/v1/catalog/sync", null, "kanon-sync-missing-catalog");
        assertRejected("/api/v1/catalog/sync", "wrong-catalog-token", "kanon-sync-wrong-catalog");
        assertRejected("/api/v1/items/sync-from-kanon", null, "kanon-sync-missing-items");
        assertRejected("/api/v1/items/sync-from-kanon", "wrong-items-token", "kanon-sync-wrong-items");
    }

    private void assertRejected(String uri, String token, String skillName) {
        WebTestClient.RequestBodySpec spec = client.post().uri(uri)
                .header("Content-Type", "application/json");
        if (token != null) {
            spec = spec.header(ServiceTokenGuard.HEADER, token);
        }
        spec.bodyValue(skillPayload(skillName, "1.0.0", "Rejected", "# rejected"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)
                .expectBody(String.class)
                .isEqualTo("Dienst-Token fehlt oder ist ungültig.");
        assertThat(publishedVersionCount(skillName)).isZero();
    }

    private int publishedVersionCount(String skillName) {
        Integer count = new TransactionTemplate(transactionManager).execute(status -> {
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :id, true)")
                    .setParameter("id", TestSeeds.TENANT_PAPPLIC.toString())
                    .getSingleResult();
            return itemRepository.findByTenantIdAndNameAndScopeTypeAndScopeId(
                            TestSeeds.TENANT_PAPPLIC, skillName, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC)
                    .map(item -> (int) versionRepository.findByItemId(item.getId()).stream()
                            .filter(version -> version.getLifecycle() == Lifecycle.PUBLISHED)
                            .count())
                    .orElse(0);
        });
        return count == null ? 0 : count;
    }

    private static String skillPayload(String skillName, String version, String displayName, String content) {
        return """
                {
                    "skillName": "%s",
                    "displayName": "%s",
                    "version": "%s",
                    "description": "Integration tested skill from KANON",
                    "content": "%s",
                    "itemType": "RESOURCE",
                    "scopeType": "TENANT",
                    "tenantId": "%s",
                    "sha256": "%s"
                }
                """.formatted(skillName, displayName, version, content, TestSeeds.TENANT_PAPPLIC,
                sha256Hex(content));
    }

    private static String sha256Hex(String content) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
