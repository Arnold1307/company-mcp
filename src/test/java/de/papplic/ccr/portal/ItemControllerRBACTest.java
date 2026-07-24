package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ItemControllerRBACTest extends BaseIntegrationTest {

    @Autowired
    WebTestClient client;

    private static String createItemBody(String name) {
        return """
                {
                    "name": "%s",
                    "displayName": "RBAC Test Item",
                    "description": "Created by RBAC test",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(name, TestSeeds.TENANT_PAPPLIC);
    }

    @Test
    void createItem_asAdmin_succeeds() {
        // Alice is ADMIN on the tenant — creation is allowed.
        // Capture the id and delete afterwards so the item count stays stable
        // for other integration tests that assert an exact count.
        byte[] response = client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(createItemBody("rbac-admin-created-item"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("rbac-admin-created-item")
                .returnResult()
                .getResponseBody();

        String id = new String(response).replaceAll(".*\"id\"\\s*:\\s*\"([0-9a-fA-F-]+)\".*", "$1");

        // Cleanup
        client.delete().uri("/api/v1/items/" + id)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();
    }

    @Test
    void createItem_asNonAdmin_returns403() {
        // Carol has no roles — creation must be forbidden and must not mutate state.
        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(createItemBody("rbac-carol-forbidden-item"))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void deleteItem_asNonAdmin_returns403() {
        // Carol cannot delete a tenant item.
        client.delete().uri("/api/v1/items/" + TestSeeds.ITEM_CODE_FORMATTER_TENANT)
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }
}
