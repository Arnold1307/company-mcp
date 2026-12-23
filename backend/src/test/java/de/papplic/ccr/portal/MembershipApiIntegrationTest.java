package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.TprItemRepository;
import de.papplic.ccr.iam.*;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Member and role management API (Task 1.3). Every test leaves alice, bob and carol in their
 * seed state: alice TENANT ADMIN, bob EDITOR on demo-shop and VIEWER on backend-api, carol unbound.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MembershipApiIntegrationTest extends BaseIntegrationTest {

    @Autowired WebTestClient client;
    @Autowired RoleBindingRepository roleBindingRepo;
    @Autowired AppUserRepository userRepo;
    @Autowired ProjectRepository projectRepo;
    @Autowired TenantRepository tenantRepo;
    @Autowired TprItemRepository itemRepo;
    @Autowired ResolutionCache resolutionCache;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate tx;

    private static final String MEMBERS = "/api/v1/members";
    private static final String CAROL_ITEM = "carol-member-item";
    private static final String FOREIGN_TENANT_SLUG = "member-foreign";

    @AfterEach
    void cleanup() {
        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            itemRepo.findByTenantIdAndScopeTypeAndScopeId(TestSeeds.TENANT_PAPPLIC, ScopeType.PROJECT, TestSeeds.PROJECT_DEMO_SHOP)
                    .stream().filter(i -> CAROL_ITEM.equals(i.getName())).forEach(itemRepo::delete);
            roleBindingRepo.findByUserId(TestSeeds.USER_CAROL).forEach(roleBindingRepo::delete);
            roleBindingRepo.flush();
            ensureBinding(TestSeeds.USER_ALICE, ScopeType.TENANT, TestSeeds.TENANT_PAPPLIC, Role.ADMIN);
            ensureBinding(TestSeeds.USER_BOB, ScopeType.PROJECT, TestSeeds.PROJECT_DEMO_SHOP, Role.EDITOR);
            ensureBinding(TestSeeds.USER_BOB, ScopeType.PROJECT, TestSeeds.PROJECT_BACKEND_API, Role.VIEWER);
        });
        tenantRepo.findBySlug(FOREIGN_TENANT_SLUG).ifPresent(t -> tx.executeWithoutResult(s -> {
            tenantContext.activate(t.getId());
            projectRepo.findByTenantId(t.getId()).forEach(projectRepo::delete);
            userRepo.findAll().stream().filter(u -> t.getId().equals(u.getTenantId())).forEach(userRepo::delete);
            projectRepo.flush();
            userRepo.flush();
            tenantRepo.delete(t);
        }));
        resolutionCache.invalidateAll();
    }

    /** Restores a seed binding with exactly the given role. Must run with the papplic context active. */
    private void ensureBinding(UUID userId, ScopeType type, UUID scopeId, Role role) {
        var existing = roleBindingRepo.findByUserIdAndScopeType(userId, type).stream()
                .filter(rb -> scopeId.equals(rb.getScopeId())).findFirst();
        var rb = existing.orElseGet(RoleBinding::new);
        rb.setTenantId(TestSeeds.TENANT_PAPPLIC);
        rb.setUserId(userId);
        rb.setScopeType(type);
        rb.setScopeId(scopeId);
        rb.setRole(role);
        roleBindingRepo.saveAndFlush(rb);
    }

    // ---- helpers ------------------------------------------------------------------------------

    private WebTestClient.ResponseSpec putRole(String token, UUID userId, String scopeType, UUID scopeId, String role) {
        return client.put().uri(MEMBERS + "/" + userId + "/roles")
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .bodyValue("{\"scopeType\":\"" + scopeType + "\",\"scopeId\":\"" + scopeId + "\",\"role\":\"" + role + "\"}")
                .exchange();
    }

    private WebTestClient.ResponseSpec deleteRole(String token, UUID userId, String scopeType, UUID scopeId) {
        return client.delete().uri(MEMBERS + "/" + userId + "/roles?scopeType=" + scopeType + "&scopeId=" + scopeId)
                .header("Authorization", "Bearer " + token).exchange();
    }

    private WebTestClient.ResponseSpec get(String token, String path) {
        return client.get().uri(path).header("Authorization", "Bearer " + token).exchange();
    }

    private WebTestClient.ResponseSpec createProjectItem(String token) {
        return createItem(token, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP);
    }

    private WebTestClient.ResponseSpec createItem(String token, String scopeType, UUID scopeId) {
        return client.post().uri("/api/v1/items")
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .bodyValue("{\"name\":\"" + CAROL_ITEM + "\",\"displayName\":\"Member Item\",\"type\":\"TOOL\","
                        + "\"scopeType\":\"" + scopeType + "\",\"scopeId\":\"" + scopeId + "\"}")
                .exchange();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> members() {
        return get(TestSeeds.ALICE_TOKEN, MEMBERS).expectStatus().isOk()
                .expectBody(List.class).returnResult().getResponseBody();
    }

    private List<Map<String, Object>> membersFor(UUID userId, UUID scopeId) {
        return members().stream()
                .filter(m -> userId.toString().equals(m.get("userId")) && scopeId.toString().equals(m.get("scopeId")))
                .toList();
    }

    private long tenantAdminBindings() {
        return tx.execute(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return roleBindingRepo.findAll().stream()
                    .filter(rb -> rb.getScopeType() == ScopeType.TENANT && rb.getRole() == Role.ADMIN
                            && TestSeeds.TENANT_PAPPLIC.equals(rb.getScopeId()))
                    .count();
        });
    }

    private record Foreign(UUID tenantId, UUID projectId, UUID userId) {}

    /** Creates a second tenant with one project and one user named like a seed user. */
    private Foreign createForeignTenant() {
        var tenant = new Tenant();
        tenant.setSlug(FOREIGN_TENANT_SLUG);
        tenant.setName("Foreign");
        UUID tenantId = tenantRepo.saveAndFlush(tenant).getId();
        return tx.execute(s -> {
            tenantContext.activate(tenantId);
            var project = new Project();
            project.setTenantId(tenantId);
            project.setSlug("demo-shop");
            project.setName("Foreign Shop");
            UUID projectId = projectRepo.saveAndFlush(project).getId();
            var user = new AppUser();
            user.setTenantId(tenantId);
            user.setUsername("carol-foreign");
            user.setEmail("carol@foreign.example");
            user.setPasswordHash("x");
            UUID userId = userRepo.saveAndFlush(user).getId();
            return new Foreign(tenantId, projectId, userId);
        });
    }

    // ---- brief tests --------------------------------------------------------------------------

    @Test
    void setRole_asAdmin_grantsEditor_thenCarolCanCreateProjectItem() {
        createProjectItem(TestSeeds.CAROL_TOKEN).expectStatus().isForbidden();

        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.userId").isEqualTo(TestSeeds.USER_CAROL.toString())
                .jsonPath("$.username").isEqualTo("carol")
                .jsonPath("$.email").isEqualTo("carol@example.com")
                .jsonPath("$.scopeType").isEqualTo("PROJECT")
                .jsonPath("$.scopeId").isEqualTo(TestSeeds.PROJECT_DEMO_SHOP.toString())
                .jsonPath("$.role").isEqualTo("EDITOR");

        createProjectItem(TestSeeds.CAROL_TOKEN).expectStatus().isCreated();
    }

    @Test
    void setRole_twice_isIdempotent() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isOk();
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isOk();

        var rows = membersFor(TestSeeds.USER_CAROL, TestSeeds.PROJECT_DEMO_SHOP);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("role")).isEqualTo("EDITOR");

        // A different role updates the existing row instead of inserting a second one.
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "VIEWER")
                .expectStatus().isOk();
        rows = membersFor(TestSeeds.USER_CAROL, TestSeeds.PROJECT_DEMO_SHOP);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("role")).isEqualTo("VIEWER");
    }

    @Test
    void setRole_asEditor_returns403() {
        putRole(TestSeeds.BOB_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isForbidden();
        deleteRole(TestSeeds.BOB_TOKEN, TestSeeds.USER_ALICE, "TENANT", TestSeeds.TENANT_PAPPLIC)
                .expectStatus().isForbidden();
        get(TestSeeds.BOB_TOKEN, MEMBERS).expectStatus().isForbidden();
        get(TestSeeds.BOB_TOKEN, "/api/v1/users?q=car").expectStatus().isForbidden();
        assertThat(membersFor(TestSeeds.USER_CAROL, TestSeeds.PROJECT_DEMO_SHOP)).isEmpty();
    }

    @Test
    void setRole_asProjectOnlyAdmin_returns403() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "ADMIN")
                .expectStatus().isOk();
        putRole(TestSeeds.CAROL_TOKEN, TestSeeds.USER_CAROL, "TENANT", TestSeeds.TENANT_PAPPLIC, "ADMIN")
                .expectStatus().isForbidden();
        assertThat(tenantAdminBindings()).isEqualTo(1);
    }

    @Test
    void projectOnlyAdmin_hasNoTenantAdminRights_butKeepsTheOwnProject() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "ADMIN")
                .expectStatus().isOk();

        client.get().uri("/api/v1/admin/service-tokens")
                .header("Authorization", "Bearer " + TestSeeds.CAROL_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
        createItem(TestSeeds.CAROL_TOKEN, "TENANT", TestSeeds.TENANT_PAPPLIC).expectStatus().isForbidden();
        createItem(TestSeeds.CAROL_TOKEN, "PROJECT", TestSeeds.PROJECT_BACKEND_API).expectStatus().isForbidden();

        createProjectItem(TestSeeds.CAROL_TOKEN).expectStatus().isCreated();
    }

    @Test
    void me_reportsTheTenantRoleOnly() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "ADMIN")
                .expectStatus().isOk();

        me(TestSeeds.ALICE_TOKEN).jsonPath("$.role").isEqualTo("ADMIN");
        me(TestSeeds.CAROL_TOKEN)
                .jsonPath("$.role").doesNotExist()
                .jsonPath("$.projects[0].role").isEqualTo("ADMIN");
    }

    private WebTestClient.BodyContentSpec me(String token) {
        return client.get().uri("/api/v1/auth/me")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody();
    }

    @Test
    void setRole_userOfOtherTenant_returns404() {
        putRole(TestSeeds.ALICE_TOKEN, UUID.randomUUID(), "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isNotFound();

        Foreign foreign = createForeignTenant();
        putRole(TestSeeds.ALICE_TOKEN, foreign.userId(), "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isNotFound();
        putRole(TestSeeds.ALICE_TOKEN, foreign.userId(), "TENANT", TestSeeds.TENANT_PAPPLIC, "ADMIN")
                .expectStatus().isNotFound();
        deleteRole(TestSeeds.ALICE_TOKEN, foreign.userId(), "TENANT", TestSeeds.TENANT_PAPPLIC)
                .expectStatus().isNotFound();
        assertThat(tenantAdminBindings()).isEqualTo(1);
    }

    @Test
    void setRole_scopeOfOtherTenant_returns404() {
        Foreign foreign = createForeignTenant();

        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", foreign.projectId(), "EDITOR")
                .expectStatus().isNotFound();
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "TENANT", foreign.tenantId(), "ADMIN")
                .expectStatus().isNotFound();
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", UUID.randomUUID(), "EDITOR")
                .expectStatus().isNotFound();
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_BOB, "PROJECT", foreign.projectId())
                .expectStatus().isNotFound();

        tx.executeWithoutResult(s -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            assertThat(roleBindingRepo.findByUserId(TestSeeds.USER_CAROL)).isEmpty();
        });
    }

    @Test
    void removeLastTenantAdmin_returns409() {
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_ALICE, "TENANT", TestSeeds.TENANT_PAPPLIC)
                .expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.message").value(m -> assertThat((String) m).contains("last tenant ADMIN"));

        assertThat(tenantAdminBindings()).isEqualTo(1);
        get(TestSeeds.ALICE_TOKEN, MEMBERS).expectStatus().isOk();
    }

    @Test
    void downgradeLastTenantAdmin_returns409() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_ALICE, "TENANT", TestSeeds.TENANT_PAPPLIC, "VIEWER")
                .expectStatus().isEqualTo(409);

        assertThat(tenantAdminBindings()).isEqualTo(1);
        var alice = membersFor(TestSeeds.USER_ALICE, TestSeeds.TENANT_PAPPLIC);
        assertThat(alice).hasSize(1);
        assertThat(alice.get(0).get("role")).isEqualTo("ADMIN");
    }

    @Test
    void removeTenantAdmin_whenAnotherAdminExists_returns204() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "TENANT", TestSeeds.TENANT_PAPPLIC, "ADMIN")
                .expectStatus().isOk();
        assertThat(tenantAdminBindings()).isEqualTo(2);

        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "TENANT", TestSeeds.TENANT_PAPPLIC)
                .expectStatus().isNoContent();
        assertThat(tenantAdminBindings()).isEqualTo(1);
    }

    @Test
    void removeRole_revokesAccess() {
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_BOB, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP)
                .expectStatus().isNoContent();

        createProjectItem(TestSeeds.BOB_TOKEN).expectStatus().isForbidden();
        assertThat(membersFor(TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP)).isEmpty();
        assertThat(membersFor(TestSeeds.USER_BOB, TestSeeds.PROJECT_BACKEND_API)).hasSize(1);
    }

    @Test
    void removeRole_unknownBinding_returns404() {
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP)
                .expectStatus().isNotFound();
    }

    @Test
    void setRole_invalidBody_returns400() {
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "USER", TestSeeds.USER_CAROL, "EDITOR")
                .expectStatus().isBadRequest();
        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "OWNER")
                .expectStatus().isBadRequest();
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "USER", TestSeeds.USER_CAROL)
                .expectStatus().isBadRequest();
    }

    @Test
    void setRole_invalidatesResolutionCacheForThatUserOnly() {
        var carolKey = new ResolutionCache.CacheKey(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_CAROL, TestSeeds.PROJECT_DEMO_SHOP);
        var bobKey = new ResolutionCache.CacheKey(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_BOB, TestSeeds.PROJECT_DEMO_SHOP);
        resolutionCache.put(carolKey, List.of());
        resolutionCache.put(bobKey, List.of());

        putRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP, "EDITOR")
                .expectStatus().isOk();
        assertThat(resolutionCache.get(carolKey)).isNull();
        assertThat(resolutionCache.get(bobKey)).isNotNull();

        resolutionCache.put(carolKey, List.of());
        deleteRole(TestSeeds.ALICE_TOKEN, TestSeeds.USER_CAROL, "PROJECT", TestSeeds.PROJECT_DEMO_SHOP)
                .expectStatus().isNoContent();
        assertThat(resolutionCache.get(carolKey)).isNull();
    }

    @Test
    void listMembers_returnsSeedBindingsOfOwnTenantOnly() {
        createForeignTenant();
        var all = members();
        assertThat(all).allSatisfy(m -> assertThat(m.get("userId")).isIn(
                TestSeeds.USER_ALICE.toString(), TestSeeds.USER_BOB.toString(), TestSeeds.USER_CAROL.toString()));
        assertThat(membersFor(TestSeeds.USER_ALICE, TestSeeds.TENANT_PAPPLIC)).singleElement()
                .satisfies(m -> {
                    assertThat(m.get("username")).isEqualTo("alice");
                    assertThat(m.get("scopeType")).isEqualTo("TENANT");
                    assertThat(m.get("role")).isEqualTo("ADMIN");
                });
    }

    @Test
    void searchUsers_matchesNameOrEmailCaseInsensitiveWithinTenant() {
        createForeignTenant();
        get(TestSeeds.ALICE_TOKEN, "/api/v1/users?q=CAR").expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].id").isEqualTo(TestSeeds.USER_CAROL.toString())
                .jsonPath("$[0].username").isEqualTo("carol")
                .jsonPath("$[0].email").isEqualTo("carol@example.com");

        get(TestSeeds.ALICE_TOKEN, "/api/v1/users?q=example.com").expectStatus().isOk()
                .expectBody().jsonPath("$.length()").isEqualTo(3);

        // LIKE wildcards in the query are matched literally.
        get(TestSeeds.ALICE_TOKEN, "/api/v1/users?q=%25").expectStatus().isOk()
                .expectBody().jsonPath("$.length()").isEqualTo(0);
    }
}
