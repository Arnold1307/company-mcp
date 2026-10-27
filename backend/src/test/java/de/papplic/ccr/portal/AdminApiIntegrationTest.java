package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.dto.MemberResponse;
import de.papplic.ccr.portal.dto.ProjectResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private WebTestClient client;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void cleanup() {
        jdbcTemplate.execute("SELECT set_config('app.current_tenant_id', '" + TestSeeds.TENANT_PAPPLIC + "', false)");

        jdbcTemplate.update("""
                DELETE FROM tpr_item WHERE tenant_id = ? AND id NOT IN (
                    'f6f6f6f6-0000-4000-8000-000000000001',
                    'f6f6f6f6-0000-4000-8000-000000000002',
                    'f6f6f6f6-0000-4000-8000-000000000003',
                    'f6f6f6f6-0000-4000-8000-000000000004',
                    'f6f6f6f6-0000-4000-8000-000000000005',
                    'f6f6f6f6-0000-4000-8000-000000000006',
                    'f6f6f6f6-0000-4000-8000-000000000007',
                    'f6f6f6f6-0000-4000-8000-000000000008',
                    'f6f6f6f6-0000-4000-8000-000000000009'
                )
                """, TestSeeds.TENANT_PAPPLIC);

        jdbcTemplate.update("""
                INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, created_by)
                VALUES ('f6f6f6f6-0000-4000-8000-000000000007', 'a1a1a1a1-0000-4000-8000-000000000001',
                        'carol-snippet', 'Carol Snippet', 'Carol''s personal code snippet', 'RESOURCE',
                        'USER', 'c3c3c3c3-0000-4000-8000-000000000003', 'c3c3c3c3-0000-4000-8000-000000000003')
                ON CONFLICT (id) DO NOTHING
                """);

        jdbcTemplate.update("""
                INSERT INTO tpr_item_version (id, tenant_id, item_id, version_number, channel, lifecycle, content_type, content)
                VALUES ('17171717-0000-4000-8000-000000000007', 'a1a1a1a1-0000-4000-8000-000000000001',
                        'f6f6f6f6-0000-4000-8000-000000000007', '1.0.0', 'STABLE', 'PUBLISHED', 'RESOURCE_TEXT',
                        'Carol''s personal snippet: useful boilerplate for Spring Boot controllers.')
                ON CONFLICT (id) DO NOTHING
                """);

        jdbcTemplate.update("DELETE FROM project WHERE tenant_id = ? AND slug NOT IN ('demo-shop', 'backend-api')", TestSeeds.TENANT_PAPPLIC);

        jdbcTemplate.update("DELETE FROM role_binding WHERE tenant_id = ? AND user_id = ?", TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL);

        jdbcTemplate.update("""
                INSERT INTO role_binding (id, tenant_id, user_id, scope_type, scope_id, role)
                VALUES ('d4d4d4d4-0000-4000-8000-000000000002', ?, ?, 'PROJECT', ?, 'EDITOR')
                ON CONFLICT (user_id, scope_type, scope_id) DO UPDATE SET role = 'EDITOR'
                """, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);

        jdbcTemplate.update("""
                INSERT INTO role_binding (id, tenant_id, user_id, scope_type, scope_id, role)
                VALUES ('d4d4d4d4-0000-4000-8000-000000000003', ?, ?, 'PROJECT', ?, 'VIEWER')
                ON CONFLICT (user_id, scope_type, scope_id) DO UPDATE SET role = 'VIEWER'
                """, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_BACKEND_API);

        jdbcTemplate.update("""
                INSERT INTO role_binding (id, tenant_id, user_id, scope_type, scope_id, role)
                VALUES ('d4d4d4d4-0000-4000-8000-000000000001', ?, ?, 'TENANT', ?, 'ADMIN')
                ON CONFLICT (user_id, scope_type, scope_id) DO UPDATE SET role = 'ADMIN'
                """, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, TestSeeds.TENANT_PAPPLIC);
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

    @Test
    void listMembers_asAdmin_returnsMembers() {
        client.get().uri("/api/v1/members")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(MemberResponse.class)
                .value(members -> {
                    assertThat(members).isNotEmpty();
                    assertThat(members).extracting(MemberResponse::username)
                            .contains("alice", "bob");
                });
    }

    @Test
    void searchUsers_asAdmin_returnsMatchingUsers() {
        client.get().uri("/api/v1/users?q=carol")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].username").isEqualTo("carol");
    }

    @Test
    void setRole_asAdmin_grantsEditor_thenCarolCanCreateProjectItem() {
        String roleBody = """
                {
                    "scopeType": "PROJECT",
                    "scopeId": "%s",
                    "role": "EDITOR"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        client.put().uri("/api/v1/members/" + TestSeeds.USER_CAROL + "/roles")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(roleBody)
                .exchange()
                .expectStatus().isOk()
                .expectBody(MemberResponse.class)
                .value(res -> {
                    assertThat(res.userId()).isEqualTo(TestSeeds.USER_CAROL);
                    assertThat(res.role()).isEqualTo("EDITOR");
                    assertThat(res.scopeType()).isEqualTo("PROJECT");
                });

        String itemBody = """
                {
                    "name": "carol-demo-tool",
                    "displayName": "Carol Demo Tool",
                    "description": "Created by Carol",
                    "type": "TOOL",
                    "scopeType": "PROJECT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        byte[] itemRes = client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(itemBody)
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.name").isEqualTo("carol-demo-tool")
                .returnResult()
                .getResponseBody();

        String itemId = new String(itemRes).replaceAll(".*\"id\"\\s*:\\s*\"([0-9a-fA-F-]+)\".*", "$1");
        client.delete().uri("/api/v1/items/" + itemId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();
    }

    @Test
    void setRole_twice_isIdempotent() {
        String roleBody = """
                {
                    "scopeType": "PROJECT",
                    "scopeId": "%s",
                    "role": "EDITOR"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        client.put().uri("/api/v1/members/" + TestSeeds.USER_CAROL + "/roles")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(roleBody)
                .exchange()
                .expectStatus().isOk();

        client.put().uri("/api/v1/members/" + TestSeeds.USER_CAROL + "/roles")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(roleBody)
                .exchange()
                .expectStatus().isOk();

        client.get().uri("/api/v1/members")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(MemberResponse.class)
                .value(members -> {
                    long count = members.stream()
                            .filter(m -> TestSeeds.USER_CAROL.equals(m.userId()) && TestSeeds.PROJECT_DEMO_SHOP.equals(m.scopeId()))
                            .count();
                    assertThat(count).isEqualTo(1);
                });
    }

    @Test
    void setRole_asEditor_returns403() {
        String roleBody = """
                {
                    "scopeType": "PROJECT",
                    "scopeId": "%s",
                    "role": "EDITOR"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        client.put().uri("/api/v1/members/" + TestSeeds.USER_CAROL + "/roles")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(roleBody)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void setRole_userOfOtherTenant_returns404() {
        UUID unknownUser = UUID.randomUUID();
        String roleBody = """
                {
                    "scopeType": "PROJECT",
                    "scopeId": "%s",
                    "role": "EDITOR"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        client.put().uri("/api/v1/members/" + unknownUser + "/roles")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(roleBody)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void removeLastTenantAdmin_returns409() {
        client.delete().uri("/api/v1/members/" + TestSeeds.USER_ALICE + "/roles?scopeType=TENANT&scopeId=" + TestSeeds.TENANT_PAPPLIC)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void removeRole_revokesAccess() {
        client.delete().uri("/api/v1/members/" + TestSeeds.USER_BOB + "/roles?scopeType=PROJECT&scopeId=" + TestSeeds.PROJECT_DEMO_SHOP)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isNoContent();

        String itemBody = """
                {
                    "name": "bob-revoked-tool",
                    "displayName": "Bob Revoked Tool",
                    "description": "Should fail",
                    "type": "TOOL",
                    "scopeType": "PROJECT",
                    "scopeId": "%s"
                }
                """.formatted(TestSeeds.PROJECT_DEMO_SHOP);

        client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(itemBody)
                .exchange()
                .expectStatus().isForbidden();
    }
}
