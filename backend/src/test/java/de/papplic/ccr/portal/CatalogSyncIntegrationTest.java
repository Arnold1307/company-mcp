package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogSyncIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void syncSkillEndpointCreatesPublishedTprResource() {
        String payload = """
                {
                    "skillName": "kanon-sync-test",
                    "displayName": "KANON Sync Test",
                    "version": "1.0.0",
                    "description": "Integration tested skill from KANON",
                    "content": "# KANON Sync Test Content",
                    "itemType": "RESOURCE",
                    "scopeType": "TENANT",
                    "tenantId": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        client.post().uri("/api/v1/catalog/sync")
                .header("Content-Type", "application/json")
                .bodyValue(payload)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.name").isEqualTo("kanon-sync-test")
                .jsonPath("$.version").isEqualTo("1.0.0")
                .jsonPath("$.status").isEqualTo("PUBLISHED");

        // Alternate endpoint test
        String payloadV2 = """
                {
                    "skillName": "kanon-sync-test",
                    "displayName": "KANON Sync Test Updated",
                    "version": "1.1.0",
                    "description": "Integration tested skill v1.1.0",
                    "content": "# KANON Sync Test Content v1.1.0",
                    "itemType": "RESOURCE",
                    "scopeType": "TENANT",
                    "tenantId": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        client.post().uri("/api/v1/items/sync-from-kanon")
                .header("Content-Type", "application/json")
                .bodyValue(payloadV2)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.name").isEqualTo("kanon-sync-test")
                .jsonPath("$.version").isEqualTo("1.1.0")
                .jsonPath("$.status").isEqualTo("PUBLISHED");
    }
}