package de.papplic.ccr.mcp;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.catalog.ContentType;
import de.papplic.ccr.catalog.Enforcement;
import de.papplic.ccr.catalog.ItemService;
import de.papplic.ccr.catalog.ItemType;
import de.papplic.ccr.catalog.SubscriptionService;
import de.papplic.ccr.catalog.TprItem;
import de.papplic.ccr.catalog.VersionService;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.resolution.ResolutionCache;
import de.papplic.ccr.telemetry.TprUsageRepository;
import io.modelcontextprotocol.spec.McpSchema;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that catalog RESOURCE-type items are surfaced through the native MCP Resources
 * primitive via {@link ResourceSkillAdapter} + {@link SkillRegistrationService}.
 *
 * <p>Mirrors {@code PromptSkillAdapterIntegrationTest}, exercising the adapter methods with an
 * authenticated principal rather than the full Streamable-HTTP protocol path.
 *
 * <p>The class is {@code @Transactional} so that the few scenarios which need catalog shapes
 * absent from the seed matrix (a PFLICHT RESOURCE, an OPTIONAL RESOURCE) can create them at
 * runtime and have them rolled back — the seed migration is left untouched, keeping the exact
 * item/effective-set counts asserted by {@code TprResolverIntegrationTest} and
 * {@code CatalogServiceIntegrationTest} valid.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class ResourceSkillAdapterIntegrationTest extends BaseIntegrationTest {

    @Autowired ResourceSkillAdapter resourceAdapter;
    @Autowired SkillRegistrationService registrationService;
    @Autowired McpAuthService authService;
    @Autowired TprUsageRepository usageRepository;
    @Autowired ItemService itemService;
    @Autowired VersionService versionService;
    @Autowired SubscriptionService subscriptionService;
    @Autowired ResolutionCache cache;
    @Autowired TenantContext tenantContext;

    /**
     * The resolution cache is a process-wide singleton while the catalog rows written by these
     * tests are rolled back — clear it around every test so no phantom item leaks into a
     * neighbouring test's effective set.
     */
    @BeforeEach
    void clearCacheBefore() {
        cache.invalidateAll();
    }

    @AfterEach
    void clearCacheAfter() {
        cache.invalidateAll();
    }

    @Test
    void resourcesList_returnsResourceItems() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        var resources = resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP);

        // code-formatter is a RESOURCE at both TENANT and PROJECT scope; PROJECT wins for demo-shop.
        assertThat(resources).extracting(McpSchema.Resource::name).contains("code-formatter");

        var codeFormatter = resources.stream()
                .filter(r -> r.name().equals("code-formatter"))
                .findFirst().orElseThrow();
        assertThat(codeFormatter.uri()).isEqualTo("tpr://resources/code-formatter");
        assertThat(codeFormatter.mimeType()).isEqualTo("text/plain");
        assertThat(codeFormatter.description()).contains("Code Formatter (Project)");
        assertThat(codeFormatter.description()).contains("RESOURCE_TEXT");
    }

    @Test
    void resourcesList_excludesToolAndPromptItems() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        var resources = resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP);

        // security-scanner (TOOL), company-style-guide + shop-deploy (PROMPT) must not appear.
        assertThat(resources).extracting(McpSchema.Resource::name)
                .doesNotContain("security-scanner", "company-style-guide", "shop-deploy");
        // Everything listed really is a RESOURCE in the effective set.
        assertThat(registrationService.resolveResourceSkills(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, TestSeeds.PROJECT_DEMO_SHOP))
                .allMatch(item -> item.type() == ItemType.RESOURCE);
    }

    @Test
    void resourcesList_respectsRLS() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // Probe a foreign tenant with a fresh (userId, projectId) so the resolver cache
        // — keyed by (userId, projectId) only — cannot serve papplic's cached rows.
        UUID otherTenant = UUID.fromString("ffffffff-0000-4000-8000-0000000000ff");
        UUID foreignUser = UUID.fromString("eeeeeeee-0000-4000-8000-0000000000ee");

        assertThat(registrationService.resolveResourceSkills(otherTenant, foreignUser, null)).isEmpty();
        assertThat(resourceAdapter.listResources(principal, otherTenant, foreignUser)).isEmpty();

        // Sanity: under the correct tenant the resource IS visible (emptiness above is
        // isolation, not a resolver bug).
        assertThat(resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Resource::name).contains("code-formatter");
    }

    @Test
    void resourcesList_respectsPflicht() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // The seed matrix has no PFLICHT RESOURCE — create one (rolled back with the test).
        TprItem mandatory = publishedResource(
                "mandatory-runbook", "Mandatory Runbook", Enforcement.PFLICHT,
                ScopeType.USER, TestSeeds.USER_ALICE, "Incident runbook — mandatory reading.");

        // Even an explicit opt-out cannot remove a PFLICHT item from the effective set.
        subscriptionService.setSubscription(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, mandatory.getId(), false);

        assertThat(resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Resource::name).contains("mandatory-runbook");
    }

    @Test
    void resourcesRead_returnsContent() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        McpSchema.ReadResourceResult result = resourceAdapter.readResource(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "tpr://resources/code-formatter");

        assertThat(result.contents()).hasSize(1);
        var contents = result.contents().get(0);
        assertThat(contents).isInstanceOf(McpSchema.TextResourceContents.class);
        McpSchema.TextResourceContents text = (McpSchema.TextResourceContents) contents;
        assertThat(text.uri()).isEqualTo("tpr://resources/code-formatter");
        assertThat(text.mimeType()).isEqualTo("text/plain");
        // demo-shop context → the PROJECT-scoped version wins over the TENANT-scoped one.
        assertThat(text.text()).contains("Project-specific formatting");
    }

    @Test
    void resourcesRead_unknownUri_returnsEmpty() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // Unknown name, a name that is not a RESOURCE, and a URI outside the tpr:// prefix
        // are all graceful misses rather than errors.
        assertThat(resourceAdapter.readResource(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "tpr://resources/does-not-exist").contents()).isEmpty();
        assertThat(resourceAdapter.readResource(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "tpr://resources/security-scanner").contents()).isEmpty();
        assertThat(resourceAdapter.readResource(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "file:///etc/passwd").contents()).isEmpty();
    }

    @Test
    void resourcesRead_recordsLoadTelemetry() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);
        // tpr_usage is FORCE-RLS: the reads below must run with an active tenant context,
        // otherwise the policy hides the row that the async writer committed (finding F3).
        tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
        long beforeCount = usageRepository.count();

        resourceAdapter.readResource(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "tpr://resources/code-formatter");

        // Poll on the test thread: the RLS tenant context is bound to the test's transaction /
        // connection, so a poll executed on an Awaitility worker thread would read through a
        // context-less connection and never see the committed row (finding F3).
        Awaitility.await()
                .pollInSameThread()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(50))
                .untilAsserted(() -> assertThat(usageRepository.count()).isGreaterThan(beforeCount));

        var usage = usageRepository.findAll().stream()
                .filter(u -> u.getTenantId().equals(TestSeeds.TENANT_PAPPLIC))
                .filter(u -> u.getItemId().equals(TestSeeds.ITEM_CODE_FORMATTER_PROJECT))
                .filter(u -> u.getAction().name().equals("LOAD"))
                .findFirst();
        assertThat(usage).isPresent();
    }

    @Test
    void resourcesList_optInOptOut_honored() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // --- OPTIONAL: excluded until opted in -------------------------------------------
        TprItem optional = publishedResource(
                "optional-cheatsheet", "Optional Cheatsheet", Enforcement.OPTIONAL,
                ScopeType.USER, TestSeeds.USER_ALICE, "Cheatsheet — opt-in only.");

        assertThat(resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Resource::name).doesNotContain("optional-cheatsheet");

        subscriptionService.setSubscription(
                TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE, optional.getId(), true);

        assertThat(resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Resource::name).contains("optional-cheatsheet");

        // --- STANDARD: included until opted out -----------------------------------------
        subscriptionService.setSubscription(TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE,
                TestSeeds.ITEM_CODE_FORMATTER_PROJECT, false);

        assertThat(resourceAdapter.listResources(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Resource::name).doesNotContain("code-formatter");

        // An opted-out resource is also unreadable.
        assertThat(resourceAdapter.readResource(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "tpr://resources/code-formatter").contents()).isEmpty();
    }

    /** Creates a RESOURCE item with a single PUBLISHED STABLE version. Rolled back with the test. */
    private TprItem publishedResource(String name, String displayName, Enforcement enforcement,
                                      ScopeType scopeType, UUID scopeId, String content) {
        TprItem item = itemService.create(
                TestSeeds.TENANT_PAPPLIC, name, displayName, displayName,
                ItemType.RESOURCE, scopeType, scopeId, enforcement, TestSeeds.USER_ALICE);
        var version = versionService.create(
                TestSeeds.TENANT_PAPPLIC, item.getId(), "1.0.0", ContentType.RESOURCE_TEXT, content);
        versionService.publish(TestSeeds.TENANT_PAPPLIC, version.getId());
        cache.invalidateAll();
        return item;
    }
}
