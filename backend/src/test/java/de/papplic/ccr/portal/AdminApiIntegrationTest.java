package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.ProjectRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.portal.dto.ProjectResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TenantContext tenantContext;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            projectRepository.findAll().stream()
                    .filter(p -> !"demo-shop".equals(p.getSlug()) && !"backend-api".equals(p.getSlug()))
                    .forEach(projectRepository::delete);
        });
    }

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

    @Test
    void createProject_asAdmin_returns201() {
        String body = """
                {
                    "slug": "new-proj",
                    "name": "New Project"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ProjectResponse.class)
                .value(res -> {
                    assertThat(res.slug()).isEqualTo("new-proj");
                    assertThat(res.name()).isEqualTo("New Project");
                    assertThat(res.id()).isNotNull();
                });

        client.get().uri("/api/v1/tenants/papplic/projects/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProjectResponse.class)
                .value(res -> assertThat(res.name()).isEqualTo("New Project"));
    }

    @Test
    void createProject_asEditor_returns403() {
        String body = """
                {
                    "slug": "editor-proj",
                    "name": "Editor Project"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void createProject_duplicateSlug_returns409() {
        String body = """
                {
                    "slug": "demo-shop",
                    "name": "Duplicate Demo Shop"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void createProject_invalidSlug_returns400() {
        String body = """
                {
                    "slug": "Bad Slug",
                    "name": "Bad Slug Project"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.fields.slug").exists();
    }

    @Test
    void createProject_foreignTenantSlug_returns404() {
        String body = """
                {
                    "slug": "foreign-proj",
                    "name": "Foreign Project"
                }
                """;

        client.post().uri("/api/v1/tenants/other/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void renameProject_asAdmin_returns200() {
        String createBody = """
                {
                    "slug": "rename-proj",
                    "name": "Initial Name"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(createBody)
                .exchange()
                .expectStatus().isCreated();

        String renameBody = """
                {
                    "name": "Updated Name"
                }
                """;

        client.put().uri("/api/v1/tenants/papplic/projects/rename-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(renameBody)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProjectResponse.class)
                .value(res -> assertThat(res.name()).isEqualTo("Updated Name"));
    }

    @Test
    void deleteProject_withItems_returns409() {
        client.delete().uri("/api/v1/tenants/papplic/projects/demo-shop")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void deleteProject_emptyProject_returns204() {
        String createBody = """
                {
                    "slug": "to-delete",
                    "name": "To Delete"
                }
                """;

        client.post().uri("/api/v1/tenants/papplic/projects")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(createBody)
                .exchange()
                .expectStatus().isCreated();

        client.delete().uri("/api/v1/tenants/papplic/projects/to-delete")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        client.get().uri("/api/v1/tenants/papplic/projects/to-delete")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNotFound();
    }
}
