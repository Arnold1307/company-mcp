package de.papplic.ccr.portal;

import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.mcp.McpAuthService;
import de.papplic.ccr.mcp.McpToolProvider;
import de.papplic.ccr.resolution.ResolutionCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.awaitility.Awaitility;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Publishing a new version must deprecate the previous PUBLISHED one in the same channel.
 * The partial unique index from V10 makes the order of the two UPDATEs matter, so this
 * test checks the end state through the API.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VersionPublishIntegrationTest extends BaseIntegrationTest {

    private static final String VERSION_NUMBER = "2.0.0-publish-test";
    private static final String ROLLBACK_VERSION_NUMBER = "2.0.0-rollback-test";

    @Autowired
    WebTestClient client;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    ResolutionCache resolutionCache;

    @Autowired McpAuthService mcpAuthService;

    @Autowired McpToolProvider mcpToolProvider;

    /**
     * The test changes shared seed data. Remove the new version and restore the seeded
     * PUBLISHED one, so the other suites that read the seed see the state they expect.
     * The seed row is restored last, because the partial unique index allows only one PUBLISHED row.
     */
    @AfterEach
    void restoreSeedState() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)",
                    String.class, TestSeeds.TENANT_PAPPLIC.toString());
            jdbcTemplate.update("""
                    DELETE FROM tpr_usage
                    WHERE version_id IN (
                        SELECT id FROM tpr_item_version
                        WHERE item_id = ? AND version_number IN (?, ?)
                    )
                    """, TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT, VERSION_NUMBER, ROLLBACK_VERSION_NUMBER);
            jdbcTemplate.update("DELETE FROM tpr_item_version WHERE item_id = ? AND version_number = ?",
                    TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT, VERSION_NUMBER);
            jdbcTemplate.update("DELETE FROM tpr_item_version WHERE item_id = ? AND version_number = ?",
                    TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT, ROLLBACK_VERSION_NUMBER);
            jdbcTemplate.update("UPDATE tpr_item_version SET lifecycle = 'PUBLISHED' WHERE id = ?",
                    TestSeeds.VERSION_COMPANY_STYLE_GUIDE);
        });
        resolutionCache.invalidateAll();
    }

    private void awaitUsageForVersion(String versionId) {
        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Integer count = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)",
                        String.class, TestSeeds.TENANT_PAPPLIC.toString());
                return jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM tpr_usage WHERE version_id = ?",
                        Integer.class, UUID.fromString(versionId));
            });
            assertThat(count).isPositive();
        });
    }

    @Test
    void publishingNewVersion_deprecatesPreviousPublished() {
        String itemId = TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT.toString();
        String previousId = TestSeeds.VERSION_COMPANY_STYLE_GUIDE.toString();

        Map<?, ?> draft = client.post().uri("/api/v1/items/" + itemId + "/versions")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .bodyValue(Map.of(
                        "versionNumber", VERSION_NUMBER,
                        "contentType", "PROMPT_TEMPLATE",
                        "content", "publish test content"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        String newId = (String) draft.get("id");

        client.put().uri("/api/v1/items/" + itemId + "/versions/" + newId + "/publish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk();

        Map<?, ?> previous = client.get().uri("/api/v1/items/" + itemId + "/versions/" + previousId)
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isOk()
                .expectBody(Map.class)
                .returnResult()
                .getResponseBody();
        assertThat(previous.get("lifecycle")).isEqualTo("DEPRECATED");
    }

    @Test
    void republishDeprecatedVersion_restoresOldLoadSkillContentAndInvalidatesCache() {
        String itemId = TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT.toString();
        String previousId = TestSeeds.VERSION_COMPANY_STYLE_GUIDE.toString();
        String token = "Bearer " + TestSeeds.ALICE_TOKEN;
        var principal = mcpAuthService.authenticate(token);
        resolutionCache.invalidateAll();

        String oldContent = mcpToolProvider.loadSkill(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "company-style-guide").get("content");
        assertThat(oldContent).contains("You MUST follow the company style guide");

        Map<?, ?> draft = client.post().uri("/api/v1/items/" + itemId + "/versions")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of(
                        "versionNumber", ROLLBACK_VERSION_NUMBER,
                        "contentType", "PROMPT_TEMPLATE",
                        "content", "rollback test replacement content"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(Map.class)
                .returnResult().getResponseBody();
        String newId = (String) draft.get("id");

        client.put().uri("/api/v1/items/" + itemId + "/versions/" + newId + "/publish")
                .header("Authorization", token)
                .exchange()
                .expectStatus().isOk();
        assertThat(mcpToolProvider.loadSkill(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "company-style-guide").get("content"))
                .isEqualTo("rollback test replacement content");
        awaitUsageForVersion(newId);

        client.put().uri("/api/v1/items/" + itemId + "/versions/" + previousId + "/republish")
                .header("Authorization", token)
                .exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.lifecycle").isEqualTo("PUBLISHED");

        Map<String, String> restored = mcpToolProvider.loadSkill(principal, TestSeeds.TENANT_PAPPLIC,
                TestSeeds.PROJECT_DEMO_SHOP, "company-style-guide");
        assertThat(restored.get("content")).isEqualTo(oldContent);
        assertThat(restored.get("versionNumber")).isEqualTo("1.0.0");
    }

    @Test
    void republishPublishedVersion_returns409() {
        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT
                        + "/versions/" + TestSeeds.VERSION_COMPANY_STYLE_GUIDE + "/republish")
                .header("Authorization", "Bearer " + TestSeeds.ALICE_TOKEN)
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void republishVersion_asNonAdmin_returns403() {
        client.put().uri("/api/v1/items/" + TestSeeds.ITEM_COMPANY_STYLE_GUIDE_TENANT
                        + "/versions/" + TestSeeds.VERSION_COMPANY_STYLE_GUIDE + "/republish")
                .header("Authorization", "Bearer " + TestSeeds.BOB_TOKEN)
                .exchange()
                .expectStatus().isForbidden();
    }
}
