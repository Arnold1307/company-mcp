package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RestApiIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;

    private WebTestClient.RequestHeadersSpec<?> withAlice(WebTestClient.RequestHeadersSpec<?> spec) {
        return spec.header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN);
    }

    @Test
    void listItems() {
        client.get().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(9);
    }

    @Test
    void getItem() {
        client.get().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo("company-style-guide");
    }

    @Test
    void createAndDeleteItem() {
        String body = """
                {
                    "name": "rest-test-item",
                    "displayName": "REST Test Item",
                    "description": "Created via REST API test",
                    "type": "TOOL",
                    "scopeType": "TENANT",
                    "scopeId": "%s",
                    "enforcement": "STANDARD"
                }
                """.formatted(TestSeeds.TENANT_PAPPLIC);

        var result = client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("rest-test-item")
                .jsonPath("$.id").value(id -> {
                    // Clean up immediately so this test doesn't pollute seed data
                    // for other test classes sharing the same Testcontainers Postgres instance.
                    client.delete().uri("/api/v1/items/" + id)
                            .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                            .exchange()
                            .expectStatus().isNoContent();
                })
                .returnResult();
    }

    @Test
    void listVersions() {
        client.get().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1);
    }

    @Test
    void resolveEffectiveSet() {
        client.get().uri("/api/v1/resolve?projectSlug=demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(4);
    }

    @Test
    void listTokens() {
        client.get().uri("/api/v1/tokens")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].name").isEqualTo("alice-dev-token");
    }

    @Test
    void listSubscriptions() {
        client.get().uri("/api/v1/subscriptions")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1);
    }

    @Test
    void getTenant() {
        client.get().uri("/api/v1/tenants/papplic")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.slug").isEqualTo("papplic");
    }

    @Test
    void listProjects() {
        client.get().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2);
    }

    @Test
    void unauthenticated_returns401() {
        client.get().uri("/api/v1/items")
                .exchange()
                .expectStatus().isUnauthorized();
    }
}
