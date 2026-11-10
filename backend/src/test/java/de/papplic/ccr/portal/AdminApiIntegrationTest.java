package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.*;
import de.papplic.ccr.telemetry.TprUsage;
import de.papplic.ccr.telemetry.TprUsageRepository;
import de.papplic.ccr.telemetry.UsageAction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminApiIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;
    @Autowired ProjectRepository projectRepo;
    @Autowired RoleBindingRepository roleBindingRepo;
    @Autowired TprUsageRepository usageRepo;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate tx;

    private static final String BASE = "/api/v1/tenants/papplic/projects";
    private static final List<String> TEST_SLUGS = List.of("new-proj", "bob-proj", "del-proj", "usage-proj",
            "binding-proj", "x-proj", "pa-proj");

    /** Removes every project/binding/usage row a test may have left, so other classes see the 2 seed projects. */
    @AfterEach
    void cleanup() {
        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            for (String slug : TEST_SLUGS) {
                projectRepo.findByTenantIdAndSlug(TestSeeds.TENANT_PAPPLIC, slug).ifPresent(p -> {
                    usageRepo.findAll().stream().filter(u -> p.getId().equals(u.getProjectId()))
                            .forEach(usageRepo::delete);
                    roleBindingRepo.deleteByTenantIdAndScopeTypeAndScopeId(TestSeeds.TENANT_PAPPLIC, ScopeType.PROJECT, p.getId());
                    projectRepo.delete(p);
                });
            }
            roleBindingRepo.findByUserId(TestSeeds.USER_CAROL).forEach(roleBindingRepo::delete);
        });
    }

    private WebTestClient.ResponseSpec post(String token, String path, String body) {
        return client.post().uri(path)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec put(String token, String path, String body) {
        return client.put().uri(path)
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec delete(String token, String path) {
        return client.delete().uri(path).header("Authorization", "Bearer " + token).exchange();
    }

    private UUID createProject(String slug) {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"slug\":\"" + slug + "\",\"name\":\"P\"}").expectStatus().isCreated();
        return tx.execute(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return projectRepo.findByTenantIdAndSlug(TestSeeds.TENANT_PAPPLIC, slug).orElseThrow().getId();
        });
    }

    @Test
    void createProject_asAdmin_returns201() {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"slug\":\"new-proj\",\"name\":\"New Project\"}")
                .expectStatus().isCreated()
                .expectBody().jsonPath("$.slug").isEqualTo("new-proj");

        client.get().uri(BASE + "/new-proj")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();

        put(TestSeeds.ALICE_TOKEN, BASE + "/new-proj", "{\"name\":\"Renamed\"}")
                .expectStatus().isOk()
                .expectBody().jsonPath("$.name").isEqualTo("Renamed");

        delete(TestSeeds.ALICE_TOKEN, BASE + "/new-proj").expectStatus().isNoContent();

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
    void renameAndDelete_asEditor_return403() {
        put(TestSeeds.BOB_TOKEN, BASE + "/demo-shop", "{\"name\":\"Hacked\"}").expectStatus().isForbidden();
        delete(TestSeeds.BOB_TOKEN, BASE + "/demo-shop").expectStatus().isForbidden();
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
    void createProject_missingSlug_returns400() {
        post(TestSeeds.ALICE_TOKEN, BASE, "{\"name\":\"No slug\"}").expectStatus().isBadRequest();
    }

    @Test
    void createProject_foreignTenantSlug_returns404() {
        post(TestSeeds.ALICE_TOKEN, "/api/v1/tenants/other/projects", "{\"slug\":\"x-proj\",\"name\":\"X\"}")
                .expectStatus().isNotFound();
    }

    @Test
    void renameAndDelete_foreignTenantSlug_return404() {
        put(TestSeeds.ALICE_TOKEN, "/api/v1/tenants/other/projects/demo-shop", "{\"name\":\"X\"}").expectStatus().isNotFound();
        delete(TestSeeds.ALICE_TOKEN, "/api/v1/tenants/other/projects/demo-shop").expectStatus().isNotFound();
    }

    @Test
    void renameAndDelete_unknownProject_return404() {
        put(TestSeeds.ALICE_TOKEN, BASE + "/no-such-proj", "{\"name\":\"X\"}").expectStatus().isNotFound();
        delete(TestSeeds.ALICE_TOKEN, BASE + "/no-such-proj").expectStatus().isNotFound();
    }

    @Test
    void deleteProject_withItems_returns409() {
        delete(TestSeeds.ALICE_TOKEN, BASE + "/demo-shop").expectStatus().isEqualTo(409);
    }

    @Test
    void deleteProject_withUsageHistory_returns409AndKeepsProject() {
        UUID projectId = createProject("usage-proj");
        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            var u = new TprUsage();
            u.setTenantId(TestSeeds.TENANT_PAPPLIC);
            u.setUserId(TestSeeds.USER_ALICE);
            u.setItemId(TestSeeds.ITEM_SHOP_DEPLOY);
            u.setVersionId(UUID.fromString("17171717-0000-4000-8000-000000000005"));
            u.setProjectId(projectId);
            u.setAction(UsageAction.values()[0]);
            usageRepo.save(u);
        });

        delete(TestSeeds.ALICE_TOKEN, BASE + "/usage-proj")
                .expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").value(m -> assertThat((String) m).contains("usage history"));

        client.get().uri(BASE + "/usage-proj").header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange().expectStatus().isOk();
    }

    @Test
    void deleteProject_removesOnlyItsOwnProjectBindings() {
        UUID projectId = createProject("binding-proj");
        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            var rb = new RoleBinding();
            rb.setTenantId(TestSeeds.TENANT_PAPPLIC);
            rb.setUserId(TestSeeds.USER_CAROL);
            rb.setScopeType(ScopeType.PROJECT);
            rb.setScopeId(projectId);
            rb.setRole(Role.VIEWER);
            roleBindingRepo.save(rb);
        });
        long totalBefore = countBindings(null);

        delete(TestSeeds.ALICE_TOKEN, BASE + "/binding-proj").expectStatus().isNoContent();

        assertThat(countBindings(projectId)).isZero();
        assertThat(countBindings(null)).isEqualTo(totalBefore - 1);
        assertThat(countFor(TestSeeds.USER_BOB, ScopeType.PROJECT)).isEqualTo(2);
        assertThat(countFor(TestSeeds.USER_ALICE, ScopeType.TENANT)).isEqualTo(1);
    }

    private long countFor(UUID userId, ScopeType type) {
        return tx.execute(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return (long) roleBindingRepo.findByUserIdAndScopeType(userId, type).size();
        });
    }

    /** Counts bindings for one scope id, or all bindings when projectId is null. */
    private long countBindings(UUID projectId) {
        return tx.execute(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return roleBindingRepo.findAll().stream()
                    .filter(rb -> projectId == null || projectId.equals(rb.getScopeId())).count();
        });
    }

    @Test
    void projectMutations_asProjectOnlyAdmin_return403() {
        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            var rb = new RoleBinding();
            rb.setTenantId(TestSeeds.TENANT_PAPPLIC);
            rb.setUserId(TestSeeds.USER_CAROL);
            rb.setScopeType(ScopeType.PROJECT);
            rb.setScopeId(TestSeeds.PROJECT_DEMO_SHOP);
            rb.setRole(Role.ADMIN);
            roleBindingRepo.save(rb);
        });
        post(TestSeeds.CAROL_TOKEN, BASE, "{\"slug\":\"pa-proj\",\"name\":\"PA\"}").expectStatus().isForbidden();
        put(TestSeeds.CAROL_TOKEN, BASE + "/demo-shop", "{\"name\":\"PA\"}").expectStatus().isForbidden();
        delete(TestSeeds.CAROL_TOKEN, BASE + "/demo-shop").expectStatus().isForbidden();
    }
}
