package de.papplic.ccr.mcp;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.resolution.ResolutionCache;
import de.papplic.ccr.telemetry.TprUsageRepository;
import io.modelcontextprotocol.spec.McpSchema;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies that catalog PROMPT-type items are surfaced through the native MCP Prompts
 * primitive via {@link PromptSkillAdapter} + {@link SkillRegistrationService}.
 *
 * <p>Mirrors the direct-provider style of {@code McpIntegrationTest} (which exercises the
 * provider methods with an authenticated principal) rather than the full Streamable-HTTP
 * protocol path.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PromptSkillAdapterIntegrationTest extends BaseIntegrationTest {

    @Autowired PromptSkillAdapter promptAdapter;
    @Autowired SkillRegistrationService registrationService;
    @Autowired McpAuthService authService;
    @Autowired TprUsageRepository usageRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TenantContext tenantContext;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired ResolutionCache resolutionCache;

    @Test
    void promptsList_containsOnlyEffectivePromptItems() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        var prompts = promptAdapter.listPrompts(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP);

        // company-style-guide (PROMPT, TENANT, PFLICHT) and shop-deploy (PROMPT, PROJECT) are effective PROMPTs.
        assertThat(prompts).extracting(McpSchema.Prompt::name)
                .contains("company-style-guide", "shop-deploy");
        // security-scanner (TOOL) and code-formatter (RESOURCE) must NOT be surfaced as prompts.
        assertThat(prompts).extracting(McpSchema.Prompt::name)
                .doesNotContain("security-scanner", "code-formatter");
    }

    @Test
    void promptsList_description_derivedFromDisplayNameAndContentType() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        var prompt = promptAdapter.listPrompts(
                        principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP).stream()
                .filter(p -> p.name().equals("company-style-guide"))
                .findFirst().orElseThrow();

        assertThat(prompt.description()).contains("Company Style Guide");
        assertThat(prompt.description()).contains("PROMPT_TEMPLATE");
    }

    @Test
    void promptsList_projectScopedPromptNotVisibleInTenantOnlyScope() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // Tenant-only context (projectId = null): the PROJECT-scoped shop-deploy prompt is not effective.
        var prompts = promptAdapter.listPrompts(principal, TestSeeds.TENANT_PAPPLIC, null);

        assertThat(prompts).extracting(McpSchema.Prompt::name).contains("company-style-guide");
        assertThat(prompts).extracting(McpSchema.Prompt::name).doesNotContain("shop-deploy");
    }

    @Test
    void promptsGet_returnsPromptContentAsMessages() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        McpSchema.GetPromptResult result = promptAdapter.getPrompt(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP, "company-style-guide");

        assertThat(result.messages()).hasSize(1);
        McpSchema.PromptMessage message = result.messages().get(0);
        assertThat(message.role()).isEqualTo(McpSchema.Role.USER);
        assertThat(message.content()).isInstanceOf(McpSchema.TextContent.class);
        assertThat(((McpSchema.TextContent) message.content()).text())
                .contains("company style guide");
        assertThat(result.description()).contains("Company Style Guide");
    }

    @Test
    void promptsGet_nameNotInEffectiveSet_throws() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        assertThrows(NoSuchElementException.class, () -> promptAdapter.getPrompt(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP, "does-not-exist"));
    }

    @Test
    void promptsGet_toolItemIsNotAPrompt_throws() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // security-scanner is a TOOL, not a PROMPT — it must not be loadable via prompts/get.
        assertThrows(NoSuchElementException.class, () -> promptAdapter.getPrompt(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP, "security-scanner"));
    }

    @Test
    void promptsGet_recordsLoadTelemetry() {
        long beforeCount = countUsageEvents();
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        promptAdapter.getPrompt(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP, "company-style-guide");

        // usageRepository.count() is blocked by FORCE RLS from the test thread (no tenant context);
        // use JdbcTemplate + TenantContext inside a TransactionTemplate to bypass this.
        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(countUsageEvents()).isGreaterThan(beforeCount));

        long loadCount = transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ? AND item_id = ? AND action = 'LOAD'",
                    Long.class, TestSeeds.TENANT_PAPPLIC, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT);
        });
        assertThat(loadCount).isGreaterThan(0);
    }

    private long countUsageEvents() {
        Long count = transactionTemplate.execute(status -> {
            tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tpr_usage WHERE tenant_id = ?",
                    Long.class, TestSeeds.TENANT_PAPPLIC);
        });
        return count != null ? count : 0L;
    }

    @Test
    void tenantIsolation_promptNotVisibleUnderDifferentTenantContext() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // Probe a foreign tenant with a fresh (userId, projectId) so the resolver cache
        // — which is keyed by (userId, projectId) only — cannot serve papplic's cached rows.
        // RLS scopes catalog rows to the active tenant, so a foreign tenant sees no PROMPTs.
        UUID otherTenant = UUID.fromString("ffffffff-0000-4000-8000-0000000000ff");
        UUID foreignUser = UUID.fromString("eeeeeeee-0000-4000-8000-0000000000ee");
        assertThat(registrationService.resolvePromptSkills(otherTenant, foreignUser, null)).isEmpty();
        assertThat(promptAdapter.listPrompts(principal, otherTenant, foreignUser))
                .extracting(McpSchema.Prompt::name).doesNotContain("company-style-guide");

        // Sanity: under the correct tenant the prompt IS visible (the emptiness above is
        // isolation, not a resolver bug).
        assertThat(promptAdapter.listPrompts(principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP))
                .extracting(McpSchema.Prompt::name).contains("company-style-guide");
    }

    @Test
    void promptsGet_withTargetModel_allowsClassifiedSeedAndRejectsUnclassifiedForCloudModel() {
        var principal = authService.authenticate("Bearer " + TestSeeds.ALICE_TOKEN);

        // Seed prompt is explicitly classified INTERNAL -> gpt-4o is approved.
        McpSchema.GetPromptResult seedResult = promptAdapter.getPrompt(
                principal, TestSeeds.TENANT_PAPPLIC, TestSeeds.PROJECT_DEMO_SHOP,
                "company-style-guide", "gpt-4o");
        assertThat(seedResult.messages()).hasSize(1);

        // Unclassified prompt fails closed as RESTRICTED -> gpt-4o rejected, ollama/llama3 allowed.
        UUID itemId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String promptName = "unclassified-prompt-test-" + itemId.toString().substring(0, 8);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                jdbcTemplate.update("""
                        INSERT INTO tpr_item (id, tenant_id, name, display_name, description, type, scope_type, scope_id, created_by)
                        VALUES (?, ?, ?, ?, 'Unclassified prompt', 'PROMPT', 'TENANT', ?, ?)
                        """, itemId, TestSeeds.TENANT_PAPPLIC, promptName, promptName, TestSeeds.TENANT_PAPPLIC, TestSeeds.USER_ALICE);
                jdbcTemplate.update("""
                        INSERT INTO tpr_item_version (id, tenant_id, item_id, version_number, channel, lifecycle, content_type, content)
                        VALUES (?, ?, ?, '1.0.0', 'STABLE', 'PUBLISHED', 'PROMPT_TEMPLATE', 'Prompt without classification.')
                        """, versionId, TestSeeds.TENANT_PAPPLIC, itemId);
            });
            resolutionCache.invalidateTenant(TestSeeds.TENANT_PAPPLIC);

            assertThatThrownBy(() -> promptAdapter.getPrompt(
                    principal, TestSeeds.TENANT_PAPPLIC, null, promptName, "gpt-4o"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("violates compliance")
                    .hasMessageContaining("RESTRICTED");

            McpSchema.GetPromptResult localResult = promptAdapter.getPrompt(
                    principal, TestSeeds.TENANT_PAPPLIC, null, promptName, "ollama/llama3");
            assertThat(localResult.messages()).hasSize(1);
            Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                Long n = transactionTemplate.execute(s -> {
                    tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                    return jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM tpr_usage WHERE item_id = ?", Long.class, itemId);
                });
                assertThat(n).isGreaterThanOrEqualTo(1L);
            });
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                tenantContext.activate(TestSeeds.TENANT_PAPPLIC);
                jdbcTemplate.update("DELETE FROM tpr_usage WHERE item_id = ?", itemId);
                jdbcTemplate.update("DELETE FROM tpr_item_version WHERE id = ?", versionId);
                jdbcTemplate.update("DELETE FROM tpr_item WHERE id = ?", itemId);
            });
            resolutionCache.invalidateTenant(TestSeeds.TENANT_PAPPLIC);
        }
    }
}
