package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;

    private static final String BASE = "/api/v1/tenants/papplic/projects";

    private WebTestClient.ResponseSpec post(String token, String path, String body) {
        return client.post().uri(path)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .bodyValue(body).exchange();
    }

    @Test
    void createProject_asAdmin_returns201() {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"slug\":\"new-proj\",\"name\":\"New Project\"}")
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.slug").isEqualTo("new-proj");

        client.get().uri(BASE + "/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();

        client.put().uri(BASE + "/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .header("Content-Type", "application/json")
                .bodyValue("{\"name\":\"Renamed\"}")
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.name").isEqualTo("Renamed");

        client.delete().uri(BASE + "/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNoContent();

        client.get().uri(BASE + "/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void createProject_asEditor_returns403() {
        post(TestSeeds.BOB_TOKEN, BASE, "{\"slug\":\"bob-proj\",\"name\":\"Bob\"}")
                .expectStatus().isForbidden();
    }

    @Test
    void createProject_duplicateSlug_returns409() {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"slug\":\"demo-shop\",\"name\":\"Dup\"}")
                .expectStatus().isEqualTo(409);
    }

    @Test
    void createProject_invalidSlug_returns400() {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"slug\":\"Bad Slug\",\"name\":\"Bad\"}")
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.fields.slug").exists();
    }

    @Test
    void createProject_foreignTenantSlug_returns404() {
        post(TestSeeds.ALICE_TOKEN, "/api/v1/tenants/other/projects", "{\"slug\":\"x-proj\",\"name\":\"X\"}")
                .expectStatus().isNotFound();
    }

    @Test
    void deleteProject_withItems_returns409() {
        client.delete().uri(BASE + "/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isEqualTo(409);
    }
}
