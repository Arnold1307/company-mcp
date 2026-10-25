package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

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
                    "scopeId": "%s"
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
                .jsonPath("$.length()").isEqualTo(5);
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
    void getTenant_foreignSlug_returns404() {
        client.get().uri("/api/v1/tenants/other-tenant")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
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
    void listProjects_foreignSlug_returns404() {
        client.get().uri("/api/v1/tenants/other-tenant/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void getProject_foreignTenantSlug_returns404() {
        client.get().uri("/api/v1/tenants/other-tenant/projects/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void unauthenticated_returns401() {
        client.get().uri("/api/v1/items")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void listItems_filteredByScope() {
        // USER-scope filter returns only USER-scoped items
        client.get().uri("/api/v1/items?scope=USER")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(2); // carol-snippet + style-guide-bob-user

        // TENANT-scope filter
        client.get().uri("/api/v1/items?scope=TENANT")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(4); // 4 TENANT items from seed
    }

    @Test
    void listItems_filteredByProjectSlug() {
        client.get().uri("/api/v1/items?scope=PROJECT&projectSlug=demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(3); // shop-deploy, code-formatter-project, experimental-linter-project
    }

    @Test
    void listItems_unknownProjectSlug_returns404() {
        client.get().uri("/api/v1/items?projectSlug=nonexistent-project")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void listItems_invalidScope_returns400() {
        client.get().uri("/api/v1/items?scope=INVALID")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void listItems_withPagination_returnsPageAndHeaders() {
        client.get().uri("/api/v1/items?page=0&size=4")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Total-Count", "9")
                .expectHeader().valueEquals("X-Page-Number", "0")
                .expectHeader().valueEquals("X-Page-Size", "4")
                .expectHeader().valueEquals("X-Total-Pages", "3")
                .expectBody()
                .jsonPath("$.length()").isEqualTo(4);
    }

    @Test
    void listItems_invalidPaginationSize_returns400() {
        client.get().uri("/api/v1/items?page=0&size=0")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void listItems_negativePaginationPage_returns400() {
        client.get().uri("/api/v1/items?page=-1&size=10")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void authMe_returnsProjectsForBob() {
        client.get().uri("/api/v1/auth/me")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.username").isEqualTo("bob")
                .jsonPath("$.projects").isArray()
                .jsonPath("$.projects.length()").isEqualTo(2)
                .jsonPath("$.projects[0].slug").value(slug ->
                    assertThat(List.of("demo-shop", "backend-api")).contains((String) slug));
    }

    @Test
    void authMe_returnsEmptyProjectsForCarol() {
        client.get().uri("/api/v1/auth/me")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.projects").isArray()
                .jsonPath("$.projects.length()").isEqualTo(0);
    }

    @Test
    void authMe_returnsEmptyProjectsForAlice() {
        client.get().uri("/api/v1/auth/me")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.projects").isArray()
                .jsonPath("$.projects.length()").isEqualTo(0);
    }
}
