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
                    "scopeId": "%s"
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

    @Test
    void createUserScopedItem_asViewer_succeeds() {
        // Carol has no project roles but anyone can create USER-scoped MCPs
        String body = """
                {
                    "name": "carol-user-mcp",
                    "displayName": "Carol User MCP",
                    "type": "TOOL",
                    "scopeType": "USER",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.USER_CAROL);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("carol-user-mcp")
                .jsonPath("$.id").value(id -> {
                    client.delete().uri("/api/v1/items/" + id)
                            .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                            .exchange()
                            .expectStatus().isNoContent();
                });
    }

    @Test
    void createTenantScopedItem_asViewer_returns403() {
        String body = """
                {
                    "name": "carol-tenant-attempt",
                    "displayName": "Carol Tenant Attempt",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void editOwnUserScopedItem_succeeds() {
        // carol-snippet (f6f6f6f6-…-000000000007) is scoped to carol
        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_CAROL_SNIPPET)
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue("""
                        {"displayName": "Carol Snippet Updated", "description": "updated"}
                        """)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void editOthersUserScopedItem_returns403() {
        // ITEM_CAROL_SNIPPET is scoped to carol; alice trying to edit it should fail
        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_CAROL_SNIPPET)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue("""
                        {"displayName": "Alice Overwrite", "description": ""}
                        """)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createUserScopedItem_forOtherUser_returns403() {
        // Carol tries to create a USER-scoped MCP for Alice; ownership check must reject this
        String body = """
                {
                    "name": "carol-impersonation-attempt",
                    "displayName": "Carol Impersonation Attempt",
                    "type": "TOOL",
                    "scopeType": "USER",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.USER_ALICE);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createProjectScopedItem_asEditorOnWrongProject_returns403() {
        // Bob is VIEWER on backend-api — must be rejected even though he has EDITOR on demo-shop
        String body = """
                {
                    "name": "bob-wrong-project-attempt",
                    "displayName": "Bob Wrong Project",
                    "type": "TOOL",
                    "scopeType": "PROJECT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.PROJECT_BACKEND_API);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createProjectScopedItem_asEditorOnCorrectProject_returns201() {
        // Bob is EDITOR on demo-shop — must be allowed. Clean up afterwards to keep item count stable.
        String body = """
                {
                    "name": "bob-correct-project-%d",
                    "displayName": "Bob Correct Project",
                    "type": "TOOL",
                    "scopeType": "PROJECT",
                    "scopeId": "%s"
                }
                """.formatted(System.nanoTime(), TestSeeds.PROJECT_DEMO_SHOP);

        byte[] response = client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .returnResult()
                .getResponseBody();

        String id = new String(response).replaceAll(".*\"id\"\\s*:\\s*\"([0-9a-fA-F-]+)\".*", "$1");
        client.delete().uri("/api/v1/items/" + id)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();
    }
}
