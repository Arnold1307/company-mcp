package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.dto.ProjectResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Test
    void listProjects_returnsTypedProjectResponse() {
        client.get().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(ProjectResponse.class)
                .value(projects -> {
                    assertThat(projects).hasSize(2);
                    assertThat(projects).extracting(ProjectResponse::slug)
                            .containsExactlyInAnyOrder("demo-shop", "backend-api");
                });
    }

    @Test
    void getProject_returnsTypedProjectResponse() {
        client.get().uri("/api/v1/tenants/papplic/projects/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProjectResponse.class)
                .value(project -> {
                    assertThat(project.slug()).isEqualTo("demo-shop");
                    assertThat(project.name()).isEqualTo("Demo Shop");
                    assertThat(project.id()).isEqualTo(TestSeeds.PROJECT_DEMO_SHOP);
                    assertThat(project.createdAt()).isNotNull();
                });
    }
}
